"""
RAG 检索服务 —— 封装向量检索逻辑，为 LLM Agent 提供浙江文旅事实素材
"""
import os
import sys
import numpy as np
import pickle

# 将 zj_wenlv_rag 目录加入 path，复用已有模块
RAG_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "zj_wenlv_rag")
sys.path.insert(0, RAG_DIR)

from backend.config import DB_SAVE_PATH, EMBEDDING_MODEL_NAME


class RagService:
    """轻量级 RAG 检索服务"""

    def __init__(self):
        self._model = None
        self._embeddings = None
        self._documents = None
        self._metadatas = None
        self._loaded = False

    def _ensure_loaded(self):
        """延迟加载向量索引"""
        if self._loaded:
            return

        emb_path = os.path.join(DB_SAVE_PATH, "embeddings.npy")
        pkl_path = os.path.join(DB_SAVE_PATH, "chunks.pkl")

        if not os.path.exists(emb_path) or not os.path.exists(pkl_path):
            raise FileNotFoundError(
                f"向量索引文件不存在，请先运行 build_vector_db.py 构建向量库\n"
                f"  需要文件: {emb_path}\n"
                f"  需要文件: {pkl_path}"
            )

        self._embeddings = np.load(emb_path)
        with open(pkl_path, "rb") as f:
            chunks_data = pickle.load(f)
        self._documents = chunks_data["documents"]
        self._metadatas = chunks_data["metadatas"]
        self._loaded = True

    def _get_model(self):
        if self._model is None:
            os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")
            from sentence_transformers import SentenceTransformer
            self._model = SentenceTransformer(EMBEDDING_MODEL_NAME)
        return self._model

    def _encode(self, text: str) -> np.ndarray:
        model = self._get_model()
        vec = model.encode(text, normalize_embeddings=True)
        return vec.astype(np.float32)

    def search(self, query: str, scene_type: str = "", top_k: int = 5) -> list[dict]:
        """
        检索最相关的文旅素材

        Args:
            query: 检索查询文本
            scene_type: 场景分类筛选（城市形象宣传/景区推荐/非遗文化传播），为空则不限
            top_k: 返回条数

        Returns:
            [{"material_name": str, "scene_type": str, "content": str, "image_paths": [str]}, ...]
        """
        self._ensure_loaded()

        query_emb = self._encode(query)
        scores = np.dot(self._embeddings, query_emb)

        # 场景分类筛选
        if scene_type and scene_type.strip():
            mask = np.array(
                [m.get("scene_type") == scene_type.strip() for m in self._metadatas],
                dtype=bool,
            )
            if not mask.any():
                return []
            indices = np.where(mask)[0]
            top_indices = indices[np.argsort(scores[indices])[-top_k:][::-1]]
        else:
            top_indices = np.argsort(scores)[-top_k:][::-1]

        results = []
        for idx in top_indices:
            doc = self._documents[idx]
            meta = self._metadatas[idx]
            results.append({
                "material_name": meta.get("material_name", "未知"),
                "scene_type": meta.get("scene_type", "未知"),
                "content": doc,
                "score": float(scores[idx]),
                "image_paths": meta.get("image_paths", []),
            })

        return results

    def search_for_generation(self, city: str, scenic_spot: str, theme: str, custom_materials: str = "") -> str:
        """
        面向 LLM 生成任务的结构化检索 —— 返回拼接好的上下文文本
        """
        queries = []

        # 构建多角度检索查询（城市与景区不做关联：有景区只查景区，无景区才查城市）
        if scenic_spot:
            queries.append((f"{scenic_spot} {theme} 特色景点 历史文化", ""))
            queries.append((f"{scenic_spot} 景观特色 游览体验", "景区推荐"))
        else:
            queries.append((f"{city} {theme} 旅游特色", ""))
            queries.append((f"{city} 城市风貌 文化底蕴", "城市形象宣传"))
            queries.append((f"{city} {theme} 非遗 民俗 传统", "非遗文化传播"))

        if custom_materials:
            queries.append((custom_materials, ""))

        # 去重检索
        seen = set()
        all_results = []
        for query, scene_filter in queries:
            results = self.search(query, scene_type=scene_filter, top_k=3)
            for r in results:
                key = r["material_name"] + r["content"][:80]
                if key not in seen:
                    seen.add(key)
                    all_results.append(r)

        # 限制总素材量，避免 prompt 过长
        all_results = all_results[:12]

        # 拼接上下文
        parts = []
        for i, r in enumerate(all_results, 1):
            parts.append(
                f"【素材{i}】{r['material_name']}（{r['scene_type']}）\n"
                f"{r['content']}\n"
            )

        return "\n".join(parts)


# 单例
_rag_service_instance = None


def get_rag_service() -> RagService:
    global _rag_service_instance
    if _rag_service_instance is None:
        _rag_service_instance = RagService()
    return _rag_service_instance
