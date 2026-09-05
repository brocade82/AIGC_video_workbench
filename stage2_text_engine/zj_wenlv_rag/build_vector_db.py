import os
os.environ["HF_ENDPOINT"] = "https://hf-mirror.com"

# 恢复正确导入：加载器仍在 langchain_community
from langchain_community.document_loaders import DirectoryLoader, TextLoader
from langchain_text_splitters import RecursiveCharacterTextSplitter
from langchain_huggingface import HuggingFaceEmbeddings
from langchain_chroma import Chroma

# 路径配置
DB_SAVE_PATH = "./chroma_db"
DATA_ROOT = "./data"
IMG_ROOT = "./assets/img"

# 文本分割器
text_splitter = RecursiveCharacterTextSplitter(
    chunk_size=500,
    chunk_overlap=60
)

# 中文向量模型
embedding_model = HuggingFaceEmbeddings(
    model_name="BAAI/bge-small-zh-v1.5"
)

def load_scene_docs():
    all_docs = []
    # ========== 1、城市素材 ==========
    city_loader = DirectoryLoader(
        f"{DATA_ROOT}/city",
        glob="*.txt",
        loader_cls=TextLoader,
        loader_kwargs={"encoding": "utf-8"}
    )
    city_raw = city_loader.load()
    for doc in city_raw:
        file_name = os.path.basename(doc.metadata["source"])
        material_name = file_name.replace(".txt", "")
        img_folder = os.path.join(IMG_ROOT, "city", material_name)
        img_path_list = []
        if os.path.exists(img_folder):
            for img_name in sorted(os.listdir(img_folder)):
                if img_name.lower().endswith((".jpg", ".jpeg", ".png")):
                    full_img = os.path.join(img_folder, img_name)
                    img_path_list.append(full_img)
        doc.metadata["scene_type"] = "城市形象宣传"
        doc.metadata["material_name"] = material_name
        # 核心修复：无图片不写入image_paths，避免空列表报错
        if img_path_list:
            doc.metadata["image_paths"] = img_path_list
        chunks = text_splitter.split_documents([doc])
        all_docs.extend(chunks)

    # ========== 2、景区素材 ==========
    scenic_loader = DirectoryLoader(
        f"{DATA_ROOT}/scenic",
        glob="*.txt",
        loader_cls=TextLoader,
        loader_kwargs={"encoding": "utf-8"}
    )
    scenic_raw = scenic_loader.load()
    for doc in scenic_raw:
        file_name = os.path.basename(doc.metadata["source"])
        material_name = file_name.replace(".txt", "")
        img_folder = os.path.join(IMG_ROOT, "scenic", material_name)
        img_path_list = []
        if os.path.exists(img_folder):
            for img_name in sorted(os.listdir(img_folder)):
                if img_name.lower().endswith((".jpg", ".jpeg", ".png")):
                    full_img = os.path.join(img_folder, img_name)
                    img_path_list.append(full_img)
        doc.metadata["scene_type"] = "景区推荐"
        doc.metadata["material_name"] = material_name
        if img_path_list:
            doc.metadata["image_paths"] = img_path_list
        chunks = text_splitter.split_documents([doc])
        all_docs.extend(chunks)

    # ========== 3、非遗素材 ==========
    intangible_loader = DirectoryLoader(
        f"{DATA_ROOT}/intangible",
        glob="*.txt",
        loader_cls=TextLoader,
        loader_kwargs={"encoding": "utf-8"}
    )
    intangible_raw = intangible_loader.load()
    for doc in intangible_raw:
        file_name = os.path.basename(doc.metadata["source"])
        material_name = file_name.replace(".txt", "")
        img_folder = os.path.join(IMG_ROOT, "intangible", material_name)
        img_path_list = []
        if os.path.exists(img_folder):
            for img_name in sorted(os.listdir(img_folder)):
                if img_name.lower().endswith((".jpg", ".jpeg", ".png")):
                    full_img = os.path.join(img_folder, img_name)
                    img_path_list.append(full_img)
        doc.metadata["scene_type"] = "非遗文化传播"
        doc.metadata["material_name"] = material_name
        if img_path_list:
            doc.metadata["image_paths"] = img_path_list
        chunks = text_splitter.split_documents([doc])
        all_docs.extend(chunks)

    return all_docs

def save_lightweight_index(vectordb, documents):
    """保存轻量级向量索引，供 test_rag_search.py 快速加载"""
    import numpy as np
    import pickle

    # 从 Chroma 中提取所有数据
    all_data = vectordb.get(include=["embeddings", "documents", "metadatas"])
    embeddings = np.array(all_data["embeddings"]).astype(np.float32)
    # L2 归一化，使得点积 = 余弦相似度
    norms = np.linalg.norm(embeddings, axis=1, keepdims=True)
    norms[norms == 0] = 1.0
    embeddings = embeddings / norms

    os.makedirs(DB_SAVE_PATH, exist_ok=True)
    np.save(os.path.join(DB_SAVE_PATH, "embeddings.npy"), embeddings)
    with open(os.path.join(DB_SAVE_PATH, "chunks.pkl"), "wb") as f:
        pickle.dump({
            "documents": all_data["documents"],
            "metadatas": all_data["metadatas"],
        }, f)
    print(f"[OK] 轻量级索引已保存（共 {len(embeddings)} 条）")


if __name__ == "__main__":
    split_documents = load_scene_docs()
    print(f"文本分片总数：{len(split_documents)}")
    vectordb = Chroma.from_documents(
        documents=split_documents,
        embedding=embedding_model,
        persist_directory=DB_SAVE_PATH
    )
    print("[OK] 向量库构建完成，图文元数据写入成功")
    save_lightweight_index(vectordb, split_documents)
