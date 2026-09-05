"""
LLM 多智能体文案分镜生成模块

架构：
  用户输入 → RAG检索 → [统筹智能体] → [文案智能体] + [分镜智能体] → 结构化输出

- 统筹智能体：分析需求，规划内容方向
- 文案智能体：基于RAG素材撰写宣传文案
- 分镜智能体：将文案拆分为专业分镜脚本
"""
import json
import re
import logging
from typing import Optional
from openai import OpenAI

from backend.config import LLM_CONFIG, DURATION_SHOT_COUNT
from backend.rag_service import get_rag_service
from backend.storyboard_schema import (
    GenerateRequest, GenerateResponse, StoryboardShot, RagSource,
    PosterRequest, PosterResponse,
)

logger = logging.getLogger(__name__)


# ============================================================
# Prompt 模板
# ============================================================

COORDINATOR_SYSTEM = """你是一位资深的浙江文旅宣传策划专家，深谙浙江省各城市和景区的文化底蕴。
你的任务是分析用户需求，为文案和分镜创作提供精准的内容方向指导。

请根据用户需求和RAG素材，输出一个结构化的内容策划方案。严格按以下JSON格式输出：
{
  "core_angle": "核心创意角度（一句话）",
  "emotional_tone": "情感基调（2-3个关键词）",
  "key_elements": ["必呈现的核心元素1", "元素2", ...],
  "narrative_rhythm": "叙事节奏描述（如：慢起→递进→高潮→余韵）",
  "style_notes": "风格把控要点"
}
"""

COPYWRITER_SYSTEM = """你是一位浙江文旅宣传片金牌撰稿人，擅长用优美凝练的文字展现浙江山水人文之美。
你的文案必须：
1. 所有事实性描述（地名、景点特征、历史文化、非遗细节）必须严格基于提供的RAG素材，不得编造
2. 语言富有感染力和画面感，符合目标人群的审美
3. 适配指定的视频时长和风格
4. 善用浙江地域特色词汇，但避免空洞的套话

请严格按照以下JSON格式输出：
{
  "title": "视频标题（要有诗意和记忆点）",
  "copywriting": "完整的宣传文案，按镜头自然分段，每段用 /shot/ 分隔"
}
"""

STORYBOARD_SYSTEM = """你是一位专业的影视分镜师，精通宣传片、短视频的分镜设计。
你需要将给定的宣传文案拆分为专业的视频分镜脚本。

要求：
1. 每个镜头都标注：景别、时长、画面描述、旁白/台词、配乐风格、转场方式
2. 景别多样化：远景→全景→中景→近景→特写穿插使用，避免单调
3. 时长分配合理：重点画面给更多时间，过渡画面精简
4. 画面描述具体可执行：包含构图、色彩、运动方向、光线氛围
5. 配乐与画面情绪同步
6. 转场自然流畅，标注具体转场方式

镜头数量参考：{shot_count_range}个

请严格按照以下JSON格式输出（只输出JSON数组，不要其他内容）：
[
  {
    "shot_id": 1,
    "duration": "3s",
    "scene_type": "远景",
    "visual_description": "无人机航拍，清晨薄雾中西湖全景缓缓展开，苏堤如绿色丝带横贯湖面，柔和的暖金色晨光照亮远山轮廓",
    "narration": "在杭州，有一座湖，藏着江南最美的诗意",
    "bgm_style": "轻柔古筝散音渐入，伴随环境鸟鸣",
    "transition": "淡入"
  }
]
"""

POSTER_SYSTEM = """你是一位资深的海报文案设计师，擅长为文旅宣传创作抓人眼球的标题和文案。
请根据用户需求和RAG素材，创作一份海报文案。

严格按以下JSON格式输出：
{
  "headline": "主标题（精炼有力，8字以内为佳）",
  "subtitle": "副标题（补充说明，12字以内）",
  "body": "正文（20-40字，渲染氛围）",
  "tagline": "底部标语（如：杭州·西湖 / 诗画浙江欢迎您）",
  "style_keywords": ["风格关键词1", "关键词2", "关键词3"]
}
"""


# ============================================================
# LLM 调用封装
# ============================================================

def _get_client() -> OpenAI:
    return OpenAI(
        base_url=LLM_CONFIG["api_base"],
        api_key=LLM_CONFIG["api_key"],
    )


def _call_llm(system_prompt: str, user_prompt: str, response_format: str = "json_object") -> str:
    """通用 LLM 调用"""
    client = _get_client()
    response = client.chat.completions.create(
        model=LLM_CONFIG["model"],
        messages=[
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        temperature=LLM_CONFIG["temperature"],
        max_tokens=LLM_CONFIG["max_tokens"],
        response_format={"type": response_format},
    )
    return response.choices[0].message.content


def _parse_json(text: str) -> dict:
    """安全地从 LLM 输出中提取 JSON"""
    # 去除可能的 markdown 代码块包裹
    text = text.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    return json.loads(text)


# ============================================================
# 多智能体流水线
# ============================================================

def generate_storyboard(req: GenerateRequest) -> GenerateResponse:
    """
    主流水线：用户参数 → RAG检索 → 统筹 → 文案 → 分镜

    分 4 步执行：
    Step 1: RAG 检索浙江文旅事实素材
    Step 2: 统筹智能体 — 策划内容方向
    Step 3: 文案智能体 — 撰写宣传文案
    Step 4: 分镜智能体 — 拆分为专业分镜脚本
    """
    rag_service = get_rag_service()

    # ===== Step 1: RAG 检索 =====
    logger.info(f"[Step 1/4] RAG 检索中... 城市={req.city}, 景区={req.scenic_spot}")
    rag_context = rag_service.search_for_generation(
        city=req.city,
        scenic_spot=req.scenic_spot or "",
        theme=req.theme,
        custom_materials=req.custom_materials or "",
    )

    # 构建 RAG 来源列表
    raw_results = rag_service.search(
        query=f"{req.city} {req.scenic_spot or ''} {req.theme}",
        top_k=5,
    )
    rag_sources = [
        RagSource(
            material_name=r["material_name"],
            scene_type=r["scene_type"],
            snippet=r["content"][:200] + "..." if len(r["content"]) > 200 else r["content"],
        )
        for r in raw_results
    ]

    # 构建用户需求摘要
    user_brief = f"""
用户需求：
- 城市：{req.city}
- 景区：{req.scenic_spot or '全景介绍'}
- 主题：{req.theme}
- 目标人群：{req.target_audience}
- 视频风格：{req.video_style}
- 视频时长：{req.duration}
- 自定义素材：{req.custom_materials or '无'}

══════════ RAG检索素材（浙江本地事实依据）══════════
{rag_context}
══════════ 素材结束 ══════════
"""

    # ===== Step 2: 统筹智能体 =====
    logger.info("[Step 2/4] 统筹智能体 — 策划内容方向...")
    coordinator_prompt = user_brief + "\n请根据以上需求，给出内容策划方案（JSON格式）。"
    coordinator_raw = _call_llm(COORDINATOR_SYSTEM, coordinator_prompt)
    coordinator_result = _parse_json(coordinator_raw)
    logger.info(f"统筹结果: {coordinator_result.get('core_angle', '')[:60]}...")

    # ===== Step 3: 文案智能体 =====
    logger.info("[Step 3/4] 文案智能体 — 撰写宣传文案...")
    copywriter_prompt = f"""
{user_brief}

内容策划方向：
- 核心角度：{coordinator_result.get('core_angle', '')}
- 情感基调：{coordinator_result.get('emotional_tone', '')}
- 必呈元素：{', '.join(coordinator_result.get('key_elements', []))}
- 叙事节奏：{coordinator_result.get('narrative_rhythm', '')}
- 风格要点：{coordinator_result.get('style_notes', '')}

请根据以上信息和RAG素材，撰写完整的宣传视频文案（JSON格式）。
注意：/shot/ 分隔符数量应适配 {req.duration} 时长的视频。
"""
    copywriter_raw = _call_llm(COPYWRITER_SYSTEM, copywriter_prompt)
    copywriter_result = _parse_json(copywriter_raw)
    title = copywriter_result.get("title", f"{req.city}·{req.scenic_spot or '诗画之旅'}")
    copywriting = copywriter_result.get("copywriting", "")
    logger.info(f"文案标题: {title}")

    # ===== Step 4: 分镜智能体 =====
    logger.info("[Step 4/4] 分镜智能体 — 拆分分镜脚本...")
    shot_count_range = DURATION_SHOT_COUNT.get(req.duration, "5-8")
    storyboard_system = STORYBOARD_SYSTEM.replace("{shot_count_range}", shot_count_range)

    storyboard_prompt = f"""
视频标题：{title}
目标时长：{req.duration}
视频风格：{req.video_style}
目标人群：{req.target_audience}
城市/景区：{req.city} {req.scenic_spot or ''}

完整文案（以 /shot/ 分隔各镜头）：
{copywriting}

请将以上文案拆分为 {shot_count_range} 个镜头的专业分镜脚本（JSON数组格式）。
确保画面描述基于RAG素材中的真实场景，配乐风格贴合{req.video_style}风格。
"""
    storyboard_raw = _call_llm(STORYBOARD_SYSTEM, storyboard_prompt)
    shots_data = _parse_json(storyboard_raw)

    # 确保是数组
    if isinstance(shots_data, dict):
        # 有时 LLM 会包一层
        shots_list = shots_data.get("shots") or shots_data.get("storyboard") or []
    else:
        shots_list = shots_data

    storyboard = [
        StoryboardShot(
            shot_id=s.get("shot_id", i + 1),
            duration=s.get("duration", "3s"),
            scene_type=s.get("scene_type", "中景"),
            visual_description=s.get("visual_description", ""),
            narration=s.get("narration", ""),
            bgm_style=s.get("bgm_style", ""),
            transition=s.get("transition", "切"),
        )
        for i, s in enumerate(shots_list)
    ]

    logger.info(f"生成分镜 {len(storyboard)} 个镜头，完成！")

    return GenerateResponse(
        title=title,
        total_duration=req.duration,
        target_audience=req.target_audience,
        style=req.video_style,
        city=req.city,
        scenic_spot=req.scenic_spot or "",
        copywriting=copywriting.replace("/shot/", "\n"),
        storyboard=storyboard,
        rag_sources=rag_sources,
    )


def generate_poster(req: PosterRequest) -> PosterResponse:
    """海报文案生成"""
    rag_service = get_rag_service()
    rag_context = rag_service.search_for_generation(
        city=req.city,
        scenic_spot=req.scenic_spot or "",
        theme=req.theme,
        custom_materials=req.custom_materials or "",
    )

    prompt = f"""
城市：{req.city}
景区：{req.scenic_spot or '全景'}
主题：{req.theme}
海报风格：{req.style}
自定义素材：{req.custom_materials or '无'}

RAG参考素材：
{rag_context}

请基于以上信息创作海报文案（JSON格式）。
"""
    raw = _call_llm(POSTER_SYSTEM, prompt)
    result = _parse_json(raw)
    return PosterResponse(**result)
