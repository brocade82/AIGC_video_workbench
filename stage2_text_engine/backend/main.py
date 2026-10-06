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
import time
import uuid
from contextlib import asynccontextmanager

# 确保项目根目录在 sys.path
PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, PROJECT_ROOT)

from fastapi import FastAPI, HTTPException, UploadFile, File
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
from starlette.concurrency import run_in_threadpool
import logging
from backend.progress_logging import configure_progress_logging, REQUEST_ID, PROGRESS_LOG

configure_progress_logging()

from backend.config import (
    CITIES, SCENIC_SPOTS, THEMES, TARGET_AUDIENCES, VIDEO_STYLES, DURATIONS,
    LLM_CONFIG,
)
from backend.storyboard_schema import (
    GenerateRequest, GenerateResponse,
    SearchRequest, SearchResult,
)
from backend.agent import generate_storyboard
from backend.narration_budget import NarrationBudgetError
from backend.rag_service import get_rag_service
from backend.user_materials import save_uploaded, get_image_candidates, list_materials, delete_material, USER_UPLOAD_DIR

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app):
    logger.info('阶段二已就绪，等待生成请求；实时进度副本：%s', PROGRESS_LOG)
    yield
    logger.info('阶段二服务关闭')

app = FastAPI(
    title="浙江文旅AI生成系统",
    description="基于RAG+LLM多智能体的浙江文旅视频文案/分镜自动生成",
    version="1.0.0",
    lifespan=lifespan,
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
        "model_configured": bool(LLM_CONFIG["api_key"]) and LLM_CONFIG["api_key"] != "your-api-key-here",
        "schema_version": "2.1",
        "pid": os.getpid(),
    }


# ============================================================
# 文案分镜生成
# ============================================================
@app.post("/api/generate", response_model=GenerateResponse)
async def api_generate(req: GenerateRequest):
    """核心接口：根据参数生成视频文案+分镜脚本"""
    token = REQUEST_ID.set(uuid.uuid4().hex[:8])
    started = time.monotonic()
    logger.info('收到阶段二生成请求：城市=%s，景区=%s，目标时长=%s', req.city, req.scenic_spot or '全景', req.duration)
    try:
        return await _generate_response(req, started)
    finally:
        REQUEST_ID.reset(token)


async def _generate_response(req, started):
    # 校验城市
    if req.city not in CITIES:
        logger.warning('请求被拒绝：不支持的城市 %s', req.city)
        raise HTTPException(status_code=400, detail=f"不支持的城市：{req.city}，可选：{CITIES}")

    try:
        result = await run_in_threadpool(generate_storyboard, req)
    except NarrationBudgetError as e:
        logger.warning('阶段二旁白预算未通过（用时 %.1f 秒）：%s', time.monotonic() - started, e)
        raise HTTPException(status_code=422, detail=e.detail())
    except FileNotFoundError as e:
        logger.error('阶段二生成失败（用时 %.1f 秒）：RAG 索引未就绪', time.monotonic() - started)
        raise HTTPException(status_code=503, detail=f"RAG索引未就绪：{str(e)}")
    except Exception as e:
        logger.exception('阶段二生成失败（用时 %.1f 秒）：%s', time.monotonic() - started, e)
        raise HTTPException(status_code=500, detail=f"生成失败：{str(e)}")

    if result.generation_mode == "copywriting":
        logger.info('阶段二文案生成完成，总用时 %.1f 秒', time.monotonic() - started)
        return result

    # 为每个分镜匹配候选配图（图片索引未就绪时自动跳过，不影响文案分镜生成）
    user_imgs = get_image_candidates()
    logger.info('[分镜配图] 开始匹配候选图片')
    for shot in result.storyboard:
        shot.candidate_images = list(user_imgs)
    try:
        from backend.pexels_search import get_image_search
        matched = await run_in_threadpool(get_image_search().match_shots, result.storyboard, top_k=3)
        img_map = {m["shot_id"]: m["images"] for m in matched}
        # 用户上传的图片优先：前置到每个分镜候选图最前面，爬取图排后
        for shot in result.storyboard:
            shot.candidate_images = user_imgs + img_map.get(shot.shot_id, [])
    except Exception as e:
        logger.warning(f"分镜配图跳过：{e}")

    logger.info('阶段二请求完成：%s 个镜头，总长 %s 秒，总用时 %.1f 秒',
                len(result.storyboard), result.total_duration_seconds, time.monotonic() - started)
    return result


# ============================================================
# 素材检索
# ============================================================
@app.post("/api/search")
async def api_search(req: SearchRequest):
    """素材检索接口"""
    try:
        rag_service = get_rag_service()
        results = await run_in_threadpool(rag_service.search,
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
# 用户素材上传
# ============================================================
@app.post("/api/upload-materials")
async def api_upload_materials(files: list[UploadFile] = File(...)):
    """上传用户素材（图片/文本），持久保存，生成时优先使用"""
    if not files:
        raise HTTPException(status_code=400, detail="未选择文件")
    try:
        records = await run_in_threadpool(save_uploaded, files)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e)) from e
    return {"code": 0, "data": records}


@app.get("/api/materials")
async def api_materials():
    return {"code": 0, "data": list_materials()}


@app.delete("/api/materials/{kind}/{filename}")
async def api_delete_material(kind: str, filename: str):
    try:
        delete_material(kind, filename)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e)) from e
    except FileNotFoundError as e:
        raise HTTPException(status_code=404, detail=str(e)) from e
    return {"code": 0, "message": "素材已移除，后续生成不再使用；已生成项目不受影响"}


# ============================================================
# 本地图片（Pexels 分镜配图）静态服务 —— 必须先于 "/" 挂载
# ============================================================
PEXELS_IMG_DIR = os.path.join(PROJECT_ROOT, "zj_wenlv_rag", "assets", "img")
if os.path.exists(PEXELS_IMG_DIR):
    app.mount("/assets/img", StaticFiles(directory=PEXELS_IMG_DIR), name="assets_img")


# ============================================================
# 用户上传素材静态服务 —— 必须先于 "/" 挂载
# ============================================================
app.mount("/user_uploads", StaticFiles(directory=USER_UPLOAD_DIR, check_dir=False), name="user_uploads")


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
    from run import configure_console, main
    configure_console()
    main()
