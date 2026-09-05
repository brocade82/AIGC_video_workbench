import os
os.environ["HF_ENDPOINT"] = "https://hf-mirror.com"

import numpy as np
import pickle

DB_SAVE_PATH = "./chroma_db"    

embeddings = np.load(os.path.join(DB_SAVE_PATH, "embeddings.npy"))
with open(os.path.join(DB_SAVE_PATH, "chunks.pkl"), "rb") as f:
    chunks_data = pickle.load(f)
documents = chunks_data["documents"]
metadatas = chunks_data["metadatas"]

_model = None

def get_embedding(text):
    global _model
    if _model is None:
        print("\n加载向量模型中（首次约 10 秒）...", end="", flush=True)
        from sentence_transformers import SentenceTransformer
        _model = SentenceTransformer("BAAI/bge-small-zh-v1.5", local_files_only=True)
        print("完成\n")
    return _model.encode(text, normalize_embeddings=True).astype(np.float32)

def search_knowledge(query, scene_type=None, top_k=3):
    query_emb = get_embedding(query)
    scores = np.dot(embeddings, query_emb)

    if scene_type and scene_type.strip():
        scene_type = scene_type.strip()
        mask = np.array([m.get("scene_type") == scene_type for m in metadatas], dtype=bool)
        if not mask.any():
            print(f"\n未找到分类「{scene_type}」的素材\n")
            return
        indices = np.where(mask)[0]
        top_indices = indices[np.argsort(scores[indices])[-top_k:][::-1]]
    else:
        top_indices = np.argsort(scores)[-top_k:][::-1]

    print("=" * 70)
    print(f"查询内容：{query}")
    print(f"筛选分类：{scene_type if scene_type else '全部'}")
    print("=" * 70)

    for idx, pos in enumerate(top_indices, 1):
        doc = documents[pos]
        meta = metadatas[pos]
        print(f"\n【第{idx}条素材】")
        print(f"素材名称：{meta.get('material_name', '未知')}")
        print(f"素材分类：{meta.get('scene_type', '未知')}")
        print("文本内容片段：")
        print(doc[:297] + "..." if len(doc) > 300 else doc)
        print("\n配套图片路径：")
        if "image_paths" in meta:
            for img_path in meta["image_paths"]:
                print(f" - {img_path}")
        else:
            print(" - 暂无对应实拍图片")
        print("-" * 60)

if __name__ == "__main__":
    print("===== 浙江文旅 图文一体化检索工具 =====")
    print("可选分类：城市形象宣传 / 景区推荐 / 非遗文化传播")
    print("输入分类直接回车=不限制分类；输入 quit 退出程序\n")

    while True:
        input_q = input("请输入检索问题：").strip()
        if input_q.lower() == "quit":
            print("程序退出")
            break
        input_cat = input("指定分类（回车不限）：").strip()
        search_knowledge(query=input_q, scene_type=input_cat, top_k=1)
