"""
全局配置模块
"""
import os
from dotenv import load_dotenv

# ======== 路径配置 ========
BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RAG_DIR = os.path.join(BASE_DIR, "zj_wenlv_rag")
DATA_DIR = os.path.join(RAG_DIR, "data")
IMG_DIR = os.path.join(RAG_DIR, "assets", "img")
DB_SAVE_PATH = os.path.join(RAG_DIR, "chroma_db")
load_dotenv(os.path.join(os.path.dirname(BASE_DIR), ".env"))
load_dotenv(os.path.join(BASE_DIR, ".env"))

# ======== LLM 配置 ========
# 支持 OpenAI 兼容接口（DeepSeek、通义千问、智谱等）
def _positive_int(name, default):
    value = int(os.environ.get(name, str(default)))
    if value <= 0:
        raise ValueError(f'{name} 必须是正整数')
    return value


LLM_CONFIG = {
    "api_base": os.environ.get("LLM_API_BASE", "https://api.deepseek.com/v1"),
    "api_key": os.environ.get("LLM_API_KEY", ""),
    "model": os.environ.get("LLM_MODEL", "deepseek-chat"),
    "temperature": 0.8,
    "max_tokens": _positive_int('LLM_MAX_TOKENS', 65536),
    "timeout_seconds": _positive_int('LLM_REQUEST_TIMEOUT_SECONDS', 1200),
}

# ======== 向量模型配置 ========
EMBEDDING_MODEL_NAME = "BAAI/bge-small-zh-v1.5"

# ======== 场景分类 ========
SCENE_TYPES = {
    "city": "城市形象宣传",
    "scenic": "景区推荐",
    "intangible": "非遗文化传播",
}

# ======== 可选项配置 ========
CITIES = ["杭州", "宁波", "温州", "嘉兴", "湖州", "绍兴", "金华", "衢州", "舟山", "台州", "丽水"]

SCENIC_SPOTS = [
    "西湖", "雁荡山", "乌镇", "西塘古镇", "普陀山", "神仙居",
    "天台山", "仙都", "江郎山", "横店影视城", "南浔古镇",
    "西溪国家湿地公园", "千岛湖", "台州府城", "云和梯田"
]

THEMES = ["自然风光", "人文历史", "非遗文化", "美食", "综合"]

TARGET_AUDIENCES = ["年轻人", "家庭亲子", "老年人", "游客", "商务"]

VIDEO_STYLES = ["大气磅礴", "唯美抒情", "活泼快剪", "纪实人文", "科技感"]

DURATIONS = ["15s", "30s", "60s", "90s", "3min"]

# 时长→分镜数量映射
DURATION_SHOT_COUNT = {
    "15s": "3-5",
    "30s": "5-8",
    "60s": "8-12",
    "90s": "12-18",
    "3min": "20-30",
}
