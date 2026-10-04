"""
Pexels 图片检索模块 —— 分镜文字 → 本地图片

用每张图的中文 alt 描述 + 抓取关键词构建向量索引，
复用项目已有的 BAAI/bge-small-zh-v1.5 做向量检索。

用法：
    # 1) 建索引（抓完图后跑一次；新增图片后重跑即可增量覆盖）
    python backend/pexels_search.py --build

    # 2) 测试检索
    python backend/pexels_search.py "西湖日落，波光粼粼的湖面" --top 5

    # 3) 代码中调用
    from backend.pexels_search import get_image_search
    imgs = get_image_search().search("西湖日落 波光粼粼", top_k=3)
"""
import os
import sys
import json
import pickle
import argparse
from urllib.parse import quote

import numpy as np

# ======== 路径配置 ========
PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS_DIR = os.path.join(PROJECT_ROOT, "zj_wenlv_rag", "assets")
META_PATH = os.path.join(ASSETS_DIR, "pexels_meta.jsonl")
INDEX_DIR = os.path.join(ASSETS_DIR, "pexels_index")
EMB_PATH = os.path.join(INDEX_DIR, "embeddings.npy")
RECORDS_PATH = os.path.join(INDEX_DIR, "records.pkl")

EMBEDDING_MODEL_NAME = "BAAI/bge-small-zh-v1.5"


def _build_text(record: dict) -> str:
    """每张图的可检索文本 = 抓取关键词 + 中文 alt 描述"""
    parts = [record.get("query", ""), record.get("alt", "")]
    return "。".join(p for p in parts if p and p.strip())


class PexelsImageSearch:
    """图片向量检索（轻量 numpy 索引，无需 Chroma）"""

    def __init__(self):
        self._model = None
        self._embeddings = None
        self._records = None
        self._loaded = False

    # ---------- 索引构建 ----------
    def build_index(self):
        """读取 pexels_meta.jsonl，生成向量索引并落盘"""
        records = self._load_records_from_meta()
        if not records:
            print("[ERROR] pexels_meta.jsonl 为空，请先运行 backend/pexels_fetcher.py 抓图")
            return

        texts = [_build_text(r) for r in records]
        print(f"对 {len(texts)} 张图片的文本进行向量化...（首次需下载/加载模型）")
        model = self._get_model()
        embeddings = model.encode(texts, normalize_embeddings=True, show_progress_bar=True)

        os.makedirs(INDEX_DIR, exist_ok=True)
        np.save(EMB_PATH, embeddings.astype(np.float32))
        with open(RECORDS_PATH, "wb") as f:
            pickle.dump(records, f)
        print(f"[OK] 图片索引已保存：{INDEX_DIR}（共 {len(records)} 张）")

    @staticmethod
    def _load_records_from_meta() -> list:
        if not os.path.exists(META_PATH):
            print(f"[ERROR] 找不到 {META_PATH}")
            return []
        records = []
        with open(META_PATH, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line:
                    records.append(json.loads(line))
        return records

    # ---------- 模型与索引加载 ----------
    def _get_model(self):
        if self._model is None:
            os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")
            from sentence_transformers import SentenceTransformer
            self._model = SentenceTransformer(EMBEDDING_MODEL_NAME)
        return self._model

    def _ensure_loaded(self):
        if self._loaded:
            return
        if not os.path.exists(EMB_PATH) or not os.path.exists(RECORDS_PATH):
            raise FileNotFoundError(
                "图片索引不存在，请先运行：python backend/pexels_search.py --build"
            )
        # 自动增量：元数据比索引新（说明抓了新图）时自动重建，无需手动 --build
        if (os.path.exists(META_PATH)
                and os.path.getmtime(META_PATH) > os.path.getmtime(EMB_PATH)):
            print("[pexels_search] 检测到新图片，自动重建索引...")
            self.build_index()
        self._embeddings = np.load(EMB_PATH)
        with open(RECORDS_PATH, "rb") as f:
            self._records = pickle.load(f)
        self._loaded = True

    def _encode(self, text: str) -> np.ndarray:
        return self._get_model().encode(text, normalize_embeddings=True).astype(np.float32)

    @staticmethod
    def _to_web_url(local_path: str) -> str:
        """本地路径 → 浏览器可访问 URL（图片目录挂载在 /assets/img）"""
        parts = [seg for seg in local_path.replace("\\", "/").split("/") if seg and seg != "img"]
        return "/assets/img/" + "/".join(quote(seg) for seg in parts)

    # ---------- 检索 ----------
    def search(self, query: str, top_k: int = 5) -> list:
        """按文字检索最匹配的本地图片"""
        self._ensure_loaded()
        query_emb = self._encode(query)
        scores = np.dot(self._embeddings, query_emb)

        top_k = min(top_k, len(self._records))
        top_indices = np.argsort(scores)[-top_k:][::-1]

        results = []
        for idx in top_indices:
            rec = self._records[idx]
            results.append({
                "local_path": rec.get("local_path", ""),
                "abs_path": os.path.join(ASSETS_DIR, rec.get("local_path", "")),
                "image_url": self._to_web_url(rec.get("local_path", "")),
                "alt": rec.get("alt", ""),
                "query": rec.get("query", ""),
                "photographer": rec.get("photographer", ""),
                "photographer_url": rec.get("photographer_url", ""),
                "url": rec.get("url", ""),
                "width": rec.get("width"),
                "height": rec.get("height"),
                "score": float(scores[idx]),
                "source": "pexels",
            })
        return results

    # ---------- 面向分镜 ----------
    def match_shots(self, shots, top_k: int = 3) -> list:
        """
        为每个分镜的 visual_description 检索候选图片。
        shots 可为 StoryboardShot 对象列表或 dict 列表。
        返回 [{shot_id, scene_type, visual_description, images:[...]}, ...]
        """
        matched = []
        for shot in shots:
            if hasattr(shot, "visual_description"):
                desc = shot.visual_description
                shot_id = shot.shot_id
                scene_type = shot.scene_type
            else:
                desc = shot.get("visual_description", "")
                shot_id = shot.get("shot_id", "")
                scene_type = shot.get("scene_type", "")

            matched.append({
                "shot_id": shot_id,
                "scene_type": scene_type,
                "visual_description": desc,
                "images": self.search(desc, top_k=top_k) if desc else [],
            })
        return matched


# 单例
_image_search_instance = None


def get_image_search() -> PexelsImageSearch:
    global _image_search_instance
    if _image_search_instance is None:
        _image_search_instance = PexelsImageSearch()
    return _image_search_instance


# ======== CLI ========
def main():
    parser = argparse.ArgumentParser(description="Pexels 图片检索（分镜配图）")
    parser.add_argument("query", nargs="?", help="检索文字，如：西湖日落波光粼粼")
    parser.add_argument("--build", action="store_true", help="构建/重建索引")
    parser.add_argument("--top", type=int, default=5, help="返回条数（默认5）")
    args = parser.parse_args()

    search = get_image_search()

    if args.build:
        search.build_index()
        return

    if not args.query:
        parser.error("请提供检索文字，或使用 --build 构建索引")

    print("=" * 70)
    print(f"检索：{args.query}")
    print("=" * 70)
    for i, img in enumerate(search.search(args.query, top_k=args.top), 1):
        print(f"\n【{i}】相似度 {img['score']:.3f}")
        print(f"  关键词：{img['query']}")
        print(f"  描述：{img['alt']}")
        print(f"  摄影师：{img['photographer']}")
        print(f"  本地路径：{img['abs_path']}")
        print(f"  原图页：{img['url']}")


if __name__ == "__main__":
    main()
