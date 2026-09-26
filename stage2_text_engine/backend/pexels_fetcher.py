"""
Pexels 图库抓取模块 —— 分镜配图素材库

使用 Pexels 官方 API（非爬虫）：
  1. 按关键词搜索图片（支持横竖屏、尺寸、主色过滤）
  2. 下载图片到本地 assets/img/pexels/<关键词>/
  3. 元数据追加写入 assets/pexels_meta.jsonl（一行一张，方便后续接向量库/CLIP）

用法示例：
    python backend/pexels_fetcher.py 西湖 --total 40
    python backend/pexels_fetcher.py 西湖 乌镇 千岛湖 --orientation landscape --total 60

免费额度：200 请求/小时，20,000 张/月；每翻一页搜索 = 1 次请求。
"""
import os
import sys
import time
import json
import argparse
from pathlib import Path

import requests

# ======== 路径配置 ========
PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS_DIR = os.path.join(PROJECT_ROOT, "zj_wenlv_rag", "assets")
IMG_ROOT = os.path.join(ASSETS_DIR, "img", "pexels")
META_PATH = os.path.join(ASSETS_DIR, "pexels_meta.jsonl")

PEXELS_API_URL = "https://api.pexels.com/v1/search"


# ======== 环境变量 / .env 读取 ========
def load_env():
    """轻量加载项目根目录 .env（不覆盖已存在的系统环境变量）"""
    env_path = os.path.join(PROJECT_ROOT, ".env")
    if not os.path.exists(env_path):
        return
    with open(env_path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, _, value = line.partition("=")
            key, value = key.strip(), value.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = value


def get_api_key() -> str:
    load_env()
    key = os.environ.get("PEXELS_API_KEY", "").strip()
    if not key or key == "your-pexels-api-key-here":
        raise RuntimeError(
            "未配置 PEXELS_API_KEY！请复制 .env.example 为 .env，"
            "并填入 https://www.pexels.com/api/ 获取的密钥。"
        )
    return key


# ======== API 请求 ========
def search_photos(
    query: str,
    per_page: int = 80,
    page: int = 1,
    orientation: str = "landscape",
    size: str = None,
    color: str = None,
    locale: str = "zh-CN",
) -> dict:
    """调用 Pexels 搜索接口，返回原始 JSON。失败/限流时自动重试。"""
    params = {
        "query": query,
        "per_page": min(per_page, 80),
        "page": page,
        "orientation": orientation,
        "locale": locale,
    }
    if size:
        params["size"] = size
    if color:
        params["color"] = color

    headers = {"Authorization": get_api_key()}

    for attempt in range(3):
        resp = requests.get(PEXELS_API_URL, headers=headers, params=params, timeout=30)
        if resp.status_code == 200:
            return resp.json()
        if resp.status_code == 429:  # 触发限流，退避重试
            wait = 30 * (attempt + 1)
            print(f"  ⚠️  触发限流(429)，{wait}s 后重试...")
            time.sleep(wait)
            continue
        resp.raise_for_status()
    raise RuntimeError("请求 Pexels 失败：重试次数已用尽")


# ======== 下载与元数据 ========
def _safe_query(query: str) -> str:
    """关键词转成合法文件夹名"""
    return "".join(c if c not in r'\/:*?"<>|' else "_" for c in query).strip()


def download_image(url: str, dest_path: str) -> bool:
    """流式下载图片到本地，成功返回 True"""
    if os.path.exists(dest_path) and os.path.getsize(dest_path) > 0:
        return True
    os.makedirs(os.path.dirname(dest_path), exist_ok=True)
    try:
        with requests.get(url, stream=True, timeout=60) as r:
            r.raise_for_status()
            with open(dest_path, "wb") as f:
                for chunk in r.iter_content(chunk_size=8192):
                    f.write(chunk)
        return True
    except Exception as e:
        print(f"  ✗ 下载失败 {url}: {e}")
        return False


def load_existing_ids() -> set:
    """读取已有元数据，返回已抓取的图片 id 集合（用于去重）"""
    ids = set()
    if os.path.exists(META_PATH):
        with open(META_PATH, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    ids.add(json.loads(line)["id"])
                except (json.JSONDecodeError, KeyError):
                    continue
    return ids


def append_metadata(records: list):
    """追加元数据到 JSONL"""
    os.makedirs(ASSETS_DIR, exist_ok=True)
    with open(META_PATH, "a", encoding="utf-8") as f:
        for rec in records:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")


def fetch_keyword(
    query: str,
    total: int = 40,
    orientation: str = "landscape",
    size: str = None,
    color: str = None,
    skip_existing: bool = True,
) -> int:
    """
    抓取单个关键词的图片。返回本次新下载数量。
    图片存 IMG_ROOT/<关键词>/pexels_<id>.jpg，元数据追加 META_PATH。
    """
    existing_ids = load_existing_ids() if skip_existing else set()
    save_dir = os.path.join(IMG_ROOT, _safe_query(query))
    fetched, new_count, page = 0, 0, 1

    print(f"\n[关键词] {query}（目标 {total} 张，横竖屏={orientation}）")

    while fetched < total:
        data = search_photos(query, per_page=80, page=page, orientation=orientation,
                             size=size, color=color)
        photos = data.get("photos", [])
        if not photos:
            break

        records = []
        for p in photos:
            if fetched >= total:
                break
            pid = p["id"]
            if pid in existing_ids:
                fetched += 1
                continue

            # 选尺寸：large2x → large → original（兼顾清晰度与体积）
            src = p.get("src", {})
            dl_url = src.get("large2x") or src.get("large") or src.get("original")
            if not dl_url:
                continue

            ext = os.path.splitext(dl_url.split("?")[0])[1] or ".jpg"
            local_path = os.path.join(save_dir, f"pexels_{pid}{ext}")
            rel_path = os.path.relpath(local_path, ASSETS_DIR).replace(os.sep, "/")

            if download_image(dl_url, local_path):
                records.append({
                    "id": pid,
                    "query": query,
                    "local_path": rel_path,
                    "width": p.get("width"),
                    "height": p.get("height"),
                    "orientation": orientation,
                    "photographer": p.get("photographer"),
                    "photographer_url": p.get("photographer_url"),
                    "url": p.get("url"),
                    "alt": p.get("alt"),
                    "avg_color": p.get("avg_color"),
                    "download_url": dl_url,
                })
                existing_ids.add(pid)
                new_count += 1
            fetched += 1

        if records:
            append_metadata(records)

        # 免费额度友好：翻页间隔
        if fetched < total:
            time.sleep(1)
        page += 1

    print(f"  [OK] 新增 {new_count} 张，累计处理 {fetched} 张 → {save_dir}")
    return new_count


# ======== CLI ========
def main():
    load_env()
    parser = argparse.ArgumentParser(description="Pexels 图片库抓取（分镜配图素材）")
    parser.add_argument("queries", nargs="*", help="关键词，可多个，如：西湖 乌镇 千岛湖")
    parser.add_argument("--keywords", default="", help="逗号分隔的关键词列表")
    parser.add_argument("--total", type=int, default=40, help="每个关键词抓取张数（默认40）")
    parser.add_argument("--orientation", default="landscape",
                        choices=["landscape", "portrait", "square"],
                        help="横竖屏（视频建议 landscape）")
    parser.add_argument("--size", default=None, choices=["large", "medium", "small"])
    parser.add_argument("--color", default=None,
                        help="主色过滤：red/orange/yellow/green/turquoise/blue/violet/pink/brown/black/gray/white")
    args = parser.parse_args()

    queries = list(args.queries)
    if args.keywords:
        queries += [q.strip() for q in args.keywords.split(",") if q.strip()]

    if not queries:
        parser.error("请提供至少一个关键词，例如：python backend/pexels_fetcher.py 西湖")

    try:
        get_api_key()  # 提前校验
    except RuntimeError as e:
        print(f"[ERROR] {e}")
        sys.exit(1)

    for q in queries:
        fetch_keyword(q, total=args.total, orientation=args.orientation,
                      size=args.size, color=args.color)


if __name__ == "__main__":
    main()
