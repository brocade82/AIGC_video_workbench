"""
浙江文旅AI自动生成系统 — FastAPI 后端入口

启动方式：
  cd backend
  python main.py

  # 或者
  uvicorn backend.main:app --host 0.0.0.0 --port 8080 --reload
"""
import sys
import os

# 确保项目根目录在 sys.path
PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, PROJECT_ROOT)

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
import uvicorn
import logging

from backend.config import (
    CITIES, SCENIC_SPOTS, THEMES, TARGET_AUDIENCES, VIDEO_STYLES, DURATIONS,
    LLM_CONFIG,
)
from backend.storyboard_schema import (
    GenerateRequest, GenerateResponse,
    PosterRequest, PosterResponse,
    SearchRequest, SearchResult,
)
from backend.agent import generate_storyboard, generate_poster
from backend.rag_service import get_rag_service

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
logger = logging.getLogger(__name__)

app = FastAPI(
    title="浙江文旅AI生成系统",
    description="基于RAG+LLM多智能体的浙江文旅视频文案/分镜/海报自动生成",
    version="1.0.0",
)

# CORS 允许前端跨域访问
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


# ============================================================
# 健康检查
# ============================================================
@app.get("/api/health")
async def health():
    rag_loaded = False
    try:
        rag_service = get_rag_service()
        rag_service._ensure_loaded()
        rag_loaded = True
    except Exception:
        pass

    return {
        "status": "ok",
        "rag_loaded": rag_loaded,
        "model_configured": LLM_CONFIG["api_key"] != "your-api-key-here",
    }


# ============================================================
# 文案分镜生成
# ============================================================
@app.post("/api/generate", response_model=GenerateResponse)
async def api_generate(req: GenerateRequest):
    """核心接口：根据参数生成视频文案+分镜脚本"""
    # 校验城市
    if req.city not in CITIES:
        raise HTTPException(status_code=400, detail=f"不支持的城市：{req.city}，可选：{CITIES}")

    try:
        result = generate_storyboard(req)
        return result
    except FileNotFoundError as e:
        raise HTTPException(status_code=503, detail=f"RAG索引未就绪：{str(e)}")
    except Exception as e:
        logger.exception("生成失败")
        raise HTTPException(status_code=500, detail=f"生成失败：{str(e)}")


# ============================================================
# 海报文案生成
# ============================================================
@app.post("/api/generate-poster", response_model=PosterResponse)
async def api_generate_poster(req: PosterRequest):
    """海报文案生成接口"""
    try:
        result = generate_poster(req)
        return result
    except Exception as e:
        logger.exception("海报生成失败")
        raise HTTPException(status_code=500, detail=f"生成失败：{str(e)}")


# ============================================================
# 素材检索
# ============================================================
@app.post("/api/search")
async def api_search(req: SearchRequest):
    """素材检索接口"""
    try:
        rag_service = get_rag_service()
        results = rag_service.search(
            query=req.query,
            scene_type=req.scene_type or "",
            top_k=req.top_k,
        )
        return {"code": 0, "data": results}
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"检索失败：{str(e)}")


# ============================================================
# 可选项列表
# ============================================================
@app.get("/api/options")
async def api_options():
    """返回前端下拉框所需的所有可选项"""
    return {
        "code": 0,
        "data": {
            "cities": CITIES,
            "scenic_spots": SCENIC_SPOTS,
            "themes": THEMES,
            "target_audiences": TARGET_AUDIENCES,
            "video_styles": VIDEO_STYLES,
            "durations": DURATIONS,
        },
    }


# ============================================================
# 静态文件（前端）
# ============================================================
FRONTEND_DIR = os.path.join(PROJECT_ROOT, "frontend")
if os.path.exists(FRONTEND_DIR):
    app.mount("/", StaticFiles(directory=FRONTEND_DIR, html=True), name="frontend")


# ============================================================
# 入口
# ============================================================
if __name__ == "__main__":
    print("=" * 60)
    print("  浙江文旅AI自动生成系统 v1.0")
    print("  API 文档: http://localhost:8080/docs")
    print("  前端页面: http://localhost:8080/")
    print("=" * 60)
    uvicorn.run(
        "backend.main:app",
        host="0.0.0.0",
        port=8080,
        reload=True,
    )
