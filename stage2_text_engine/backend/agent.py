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
from backend.user_materials import get_text_context
from backend.storyboard_schema import (
    GenerateRequest, GenerateResponse, StoryboardShot, RagSource,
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

STORYBOARD_SYSTEM = """你是一位专业影视分镜师。请基于给定文案与真实素材生成完整分镜。
要求：
1. 第一个镜头为片头（标题卡），最后一个为片尾（落款/品牌标语），其他为正片。
2. 每个镜头提供独立 copywriting、实际朗读的 narration、非空中英双语 subtitle_zh/subtitle_en；不得将整篇文案放入单镜头。
3. 片头片尾必须提供英文 prompt，描述画面主体、构图、风格、运镜、光线；正片也可提供。文字应由后期标题卡排版呈现。
4. 每个镜头提供 duration（如 3s）；片头片尾建议 2-4 秒，正片按内容重点分配；总和应匹配目标时长。
5. 景别多样，画面描述具体可执行；配乐贴合情绪；camera_movement 描述运镜。
6. transition 可使用切/淡入/淡出/叠化/左滑/右滑，或 cut/fade/dissolve/slideleft/slideright。
7. continuity 记录地点、时间、天气、主体状态及运动方向，避免相邻镜头跳变。
镜头数量参考：{shot_count_range} 个（含片头片尾）。
只输出 JSON 对象，格式：
{"shots":[{"shot_id":1,"shot_type":"片头","duration":"3s","scene_type":"特写",
"visual_description":"清晨西湖上叠加水墨标题卡","copywriting":"西湖晨光","narration":"西湖晨光",
"subtitle_zh":"西湖晨光","subtitle_en":"Morning Light on West Lake","emotion":"轻柔",
"bgm_style":"古筝泛音","transition":"淡入","camera_movement":"缓慢推进",
"prompt":"cinematic opening title card, ink wash style, soft morning light, slow push in",
"search_query":"西湖 清晨","continuity":{"location":"西湖","time_of_day":"清晨"}}]}
"""

# ============================================================
# LLM 调用封装
# ============================================================

def _get_client() -> OpenAI:
    if not LLM_CONFIG["api_key"] or LLM_CONFIG["api_key"] == "your-api-key-here":
        raise RuntimeError("请在项目 .env 中配置 LLM_API_KEY")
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
    content = response.choices[0].message.content
    if not content:
        raise RuntimeError("LLM 未返回可解析的 JSON 内容")
    return content


def _parse_json(text: str) -> dict:
    """安全地从 LLM 输出中提取 JSON"""
    # 去除可能的 markdown 代码块包裹
    text = text.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    return json.loads(text)


BILINGUAL_SUBTITLE_REPAIR_SYSTEM = """你是一位专业的中英双语字幕翻译与校对员。
请只补齐输入中缺失的中文字幕或英文字幕，保持原意、地名和文化专名准确，不得增加新事实。
中文字幕应自然凝练，英文字幕应适合文旅短片阅读。

严格输出以下 JSON，不要输出解释：
{"shots": [
  {
    "repair_id": 0,
    "subtitle_zh": "非空中文字幕",
    "subtitle_en": "Non-empty English subtitle"
  }
]}
"""

DURATION_SECONDS = {"15s": 15, "30s": 30, "60s": 60, "90s": 90, "3min": 180}

TRANSITION_DURATION_MS = {
    "cut": 40,
    "fade": 450,
    "dissolve": 450,
    "slideleft": 350,
    "slideright": 350,
}

def _normalize_transition(value: str, is_last: bool = False) -> str:
    if is_last:
        return "cut"
    raw = str(value or "").strip().lower()
    if raw in TRANSITION_DURATION_MS:
        return raw
    if "叠" in raw or "溶" in raw:
        return "dissolve"
    if "淡" in raw:
        return "fade"
    if "左" in raw and ("滑" in raw or "移" in raw):
        return "slideleft"
    if "右" in raw and ("滑" in raw or "移" in raw):
        return "slideright"
    return "cut"

def _split_copywriting(copywriting: str) -> list[str]:
    return [part.strip() for part in re.split(r"(?i)\s*/shot/\s*", copywriting or "") if part.strip()]

def _emotion_for(style: str, index: int) -> str:
    if "活泼" in style or "快剪" in style:
        return "欢快" if index % 2 == 0 else "明快"
    if "大气" in style or "磅礴" in style or "科技" in style:
        return "激昂" if index % 2 == 0 else "庄重"
    return "轻柔" if index % 2 == 0 else "温暖"

def _clean_text(value) -> str:
    """把 LLM 的 null 等非文本空值统一为真正的空字符串。"""
    if value is None:
        return ""
    return str(value).strip()

def _ensure_bilingual_subtitles(shots_list: list[dict]) -> list[dict]:
    """
    保证每个分镜同时具备中英文字幕。

    中文缺失但旁白存在时直接使用旁白；其余缺失项交给阶段二文本模型一次性补译。
    补译结果仍不完整时立即终止，禁止单语分镜进入后续媒体生成阶段。
    """
    normalized_shots: list[dict] = []
    missing: list[dict] = []

    for index, raw_shot in enumerate(shots_list):
        if not isinstance(raw_shot, dict):
            raise RuntimeError(f"第 {index + 1} 个分镜格式无效，无法校验双语字幕")

        shot = dict(raw_shot)
        narration = _clean_text(shot.get("narration"))
        subtitle_zh = _clean_text(shot.get("subtitle_zh")) or narration
        subtitle_en = _clean_text(shot.get("subtitle_en"))
        shot["subtitle_zh"] = subtitle_zh
        shot["subtitle_en"] = subtitle_en
        normalized_shots.append(shot)

        if not subtitle_zh or not subtitle_en:
            missing.append({
                "repair_id": index,
                "narration": narration,
                "copywriting": _clean_text(shot.get("copywriting")),
                "subtitle_zh": subtitle_zh,
                "subtitle_en": subtitle_en,
            })

    if missing:
        logger.warning("检测到 %s 个分镜的双语字幕不完整，启动批量补译", len(missing))
        repair_prompt = (
            "请补齐下列分镜缺失的语言，并为每项同时返回非空 subtitle_zh 和 subtitle_en。"
            "已有字幕不得改变含义：\n"
            + json.dumps({"shots": missing}, ensure_ascii=False)
        )
        repaired_raw = _call_llm(BILINGUAL_SUBTITLE_REPAIR_SYSTEM, repair_prompt)
        repaired_data = _parse_json(repaired_raw)
        repaired_items = repaired_data.get("shots", []) if isinstance(repaired_data, dict) else []
        repaired_by_id = {
            item.get("repair_id"): item
            for item in repaired_items
            if isinstance(item, dict) and isinstance(item.get("repair_id"), int)
        }

        for item in missing:
            repair_id = item["repair_id"]
            repair = repaired_by_id.get(repair_id, {})
            shot = normalized_shots[repair_id]
            if not shot["subtitle_zh"]:
                shot["subtitle_zh"] = _clean_text(repair.get("subtitle_zh"))
            if not shot["subtitle_en"]:
                shot["subtitle_en"] = _clean_text(repair.get("subtitle_en"))

    incomplete = [
        index + 1
        for index, shot in enumerate(normalized_shots)
        if not _clean_text(shot.get("subtitle_zh"))
        or not _clean_text(shot.get("subtitle_en"))
    ]
    if incomplete:
        shot_numbers = "、".join(str(number) for number in incomplete)
        raise RuntimeError(f"分镜 {shot_numbers} 的双语字幕补齐失败，已停止生成以避免单语成片")

    return normalized_shots


def _parse_duration(dur) -> float:
    """解析镜头时长字符串为秒数，支持 '3s'/'3'/'2.5s'/'0.5' 等，解析失败返回 3 秒"""
    s = str(dur).strip().lower().replace("秒", "").replace("s", "").strip()
    try:
        return float(s)
    except ValueError:
        return 3.0


def _format_timecode(seconds: float) -> str:
    """秒数 → MM:SS 时间码（如 65 → 01:05）"""
    seconds = max(0, int(round(seconds)))
    m, s = divmod(seconds, 60)
    return f"{m:02d}:{s:02d}"


def _allocate_durations(shots: list[dict], total_seconds: int) -> list[int]:
    """保留短片头片尾，按模型给出的正片权重分配剩余整秒，精确匹配总长。"""
    import math
    count = len(shots)
    if count * 2 > total_seconds:
        raise RuntimeError("分镜过多，无法在目标时长内为每个镜头分配至少 2 秒")
    weights = [_parse_duration(s.get("duration", "3s")) for s in shots]
    weights = [w if math.isfinite(w) and w > 0 else 3.0 for w in weights]
    durations = [2] * count
    if count == 2:
        indexes = list(range(count))
    else:
        # 给正片预留最低时长，再使用不超过 4 秒的片头和片尾。
        room = total_seconds - count * 2
        for index in [0, count - 1]:
            extra = min(room, max(0, min(4, round(weights[index])) - 2))
            durations[index] += extra
            room -= extra
        indexes = list(range(1, count - 1))
    remaining = total_seconds - sum(durations)
    weight_sum = sum(weights[i] for i in indexes)
    shares = {i: remaining * weights[i] / weight_sum for i in indexes}
    for i in indexes:
        durations[i] += math.floor(shares[i])
    remainder = total_seconds - sum(durations)
    for i in sorted(indexes, key=lambda i: (-(shares[i] % 1), i))[:remainder]:
        durations[i] += 1
    return durations


def _build_rag_context(rag_service, city: str, scenic_spot: str, theme: str, custom_materials: str) -> str:
    """RAG 检索素材，并前置用户上传的文本素材（用户素材优先）"""
    ctx = rag_service.search_for_generation(
        city=city,
        scenic_spot=scenic_spot or "",
        theme=theme,
        custom_materials=custom_materials or "",
    )
    user_text = get_text_context()
    if user_text:
        ctx = user_text + "\n\n" + ctx
    return ctx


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
    rag_context = _build_rag_context(rag_service, req.city, req.scenic_spot, req.theme, req.custom_materials)

    # 构建 RAG 来源列表（有景区查景区，没景区查城市，二者不做关联）
    search_subject = req.scenic_spot or req.city
    raw_results = rag_service.search(
        query=f"{search_subject} {req.theme}",
        top_k=5,
    )
    rag_sources = [
        RagSource(
            source_id=f"rag-{i:03d}",
            source_uri=f"material://{r['material_name']}",
            score=r.get("score", 0.0),
            search_query=f"{search_subject} {req.theme}",
            material_name=r["material_name"],
            scene_type=r["scene_type"],
            snippet=r["content"][:200] + "..." if len(r["content"]) > 200 else r["content"],
        )
        for i, r in enumerate(raw_results, 1)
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
- 画幅比例：{req.aspect_ratio}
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

请将以上文案拆分为 {shot_count_range} 个镜头的专业分镜脚本（JSON对象中的 shots 数组）。
确保画面描述基于RAG素材中的真实场景，配乐风格贴合{req.video_style}风格。
"""
    storyboard_raw = _call_llm(storyboard_system, storyboard_prompt)
    shots_data = _parse_json(storyboard_raw)

    # 确保是数组
    if isinstance(shots_data, dict):
        # 有时 LLM 会包一层
        shots_list = shots_data.get("shots") or shots_data.get("storyboard") or []
    else:
        shots_list = shots_data

    if not isinstance(shots_list, list) or len(shots_list) < 2:
        raise RuntimeError("分镜至少需要片头和片尾两个镜头，请重新生成")
    shots_list = _ensure_bilingual_subtitles(shots_list)
    # 保留新项目的片头片尾结构，同时校正镜头总长并生成连续时间码。
    for i, shot in enumerate(shots_list):
        shot["shot_type"] = "片头" if i == 0 else "片尾" if i == len(shots_list) - 1 else "正片"
    total_seconds = DURATION_SECONDS.get(req.duration)
    if total_seconds is None:
        raise ValueError("不支持的视频时长")
    durations = _allocate_durations(shots_list, total_seconds)
    segments = _split_copywriting(copywriting)
    storyboard = []
    current_time = 0
    for i, shot in enumerate(shots_list):
        duration_seconds = durations[i]
        shot_copy = _clean_text(shot.get("copywriting"))
        if not shot_copy and len(segments) == len(shots_list):
            shot_copy = segments[i]
        shot_copy = shot_copy or _clean_text(shot.get("narration"))
        transition_raw = _clean_text(shot.get("transition")) or "切"
        transition_code = _normalize_transition(transition_raw, i == len(shots_list) - 1)
        prompt = _clean_text(shot.get("prompt"))
        if not prompt and shot["shot_type"] != "正片":
            prompt = ("cinematic opening title card" if i == 0 else "cinematic closing brand card") + ", ink wash style, elegant composition, soft light, slow camera movement"
        zh, en = shot["subtitle_zh"], shot["subtitle_en"]
        continuity = shot.get("continuity")
        visual = _clean_text(shot.get("visual_description"))
        storyboard.append(StoryboardShot(
            shot_id=i + 1, shot_type=shot["shot_type"], duration=f"{duration_seconds}s",
            duration_seconds=float(duration_seconds), start_time=_format_timecode(current_time),
            end_time=_format_timecode(current_time + duration_seconds),
            scene_type=_clean_text(shot.get("scene_type")) or "中景", visual_description=visual,
            copywriting=shot_copy, narration=_clean_text(shot.get("narration")),
            subtitle=f"{zh}||{en}", subtitle_zh=zh, subtitle_en=en,
            emotion=_clean_text(shot.get("emotion")) or _emotion_for(req.video_style, i),
            bgm_style=_clean_text(shot.get("bgm_style")), transition=transition_raw,
            transition_duration_ms=TRANSITION_DURATION_MS[transition_code],
            transition_note=_clean_text(shot.get("transition_note")),
            camera_movement=_clean_text(shot.get("camera_movement")) or "固定", prompt=prompt,
            search_query=_clean_text(shot.get("search_query")) or f"{req.scenic_spot or req.city} {visual[:60]}",
            rag_source_ids=shot.get("rag_source_ids") or [],
            continuity=continuity if isinstance(continuity, dict) else {},
        ))
        current_time += duration_seconds
    logger.info("生成分镜 %s 个镜头，总长 %ss，完成", len(storyboard), current_time)
    return GenerateResponse(
        title=title, total_duration=req.duration, total_duration_seconds=float(current_time),
        target_audience=req.target_audience, style=req.video_style, city=req.city,
        scenic_spot=req.scenic_spot or "", copywriting=copywriting.replace("/shot/", "\n"),
        bgm_style=next((s.bgm_style for s in storyboard if s.bgm_style), ""),
        storyboard=storyboard, rag_sources=rag_sources,
    )
