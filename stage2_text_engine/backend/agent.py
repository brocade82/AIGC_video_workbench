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
import httpx
from typing import Optional
from openai import OpenAI

from backend.config import LLM_CONFIG, DURATION_SHOT_COUNT
from backend.rag_service import get_rag_service
from backend.user_materials import get_text_context
from backend.title_card_prompts import card_visual_description, card_generation_prompt
from backend.narration_budget import required_speech_seconds, ensure_narration_fits, SPEECH_MARGIN_SECONDS
from backend.llm_json import ModelJSONError, parse_json, request_json
from backend.progress_logging import waiting_progress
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
1. 第一个镜头为片头（标题卡），最后一个为片尾（落款/宣传标语），其他为正片。片头片尾采用大幅毛笔书法标题的文旅电影设计：粗壮笔触、舒展字形，大字成为画面视觉主体，约占可用画面宽度的65%-85%，保留安全边距。根据当前景点的真实景观、文化气质、视频风格设计构图、字色与出现/收尾动效：山岳云海可以苍劲开阔，水乡古镇可以流畅温润，湖泊园林可以疏朗诗意；这些仅是方向，必须贴合具体景点，不套用同一张标题卡。字色按背景明暗选择白色、米白或深墨色，标题清晰可读。
2. 每个镜头提供独立 copywriting、实际朗读的 narration、非空中英双语 subtitle_zh/subtitle_en；不得将整篇文案放入单镜头。
3. 片头片尾必须提供英文 prompt，描述主体、构图、风格、运镜、光线和大幅书法主标题，准确引用该镜头 copywriting。明确使用 cinematic title card、large expressive Chinese brush calligraphy、bold hand-painted strokes。片头 copywriting 提炼为有景点辨识度的简洁片名，片尾 copywriting 为契合该景点的收束标语/邀约，建议6-14字；完整视频标题仍由顶层 title 保留。需要保留长标题时在同一标题区分成两行，保持大字。visual_description 和 prompt 描述同一组主标题，仅出现一次，不再设计中间小号白色描边标题或重复文字。片头片尾都不得添加底部/下方小字、副标题、英文装饰、版权行、LOGO、品牌标识码、防伪标志、二维码、水印、印章，底边保持干净。正片也可提供 prompt。
4. 每个镜头提供 duration（如 3s）；片头片尾建议 2-4 秒，正片按实际台词长度分配，总和应匹配实际成片目标时长。舒缓抒情旁白按中文每秒约 3.5 字、英文每秒约 2.1 词估算，其他风格按中文每秒约 4 字、英文每秒约 2.4 词估算；正片预留 0.5 秒收尾，片头片尾预留 1 秒。按用户实际配音语种控制朗读长度；另一语种保留准确翻译和可读性，不要求它也作为旁白在镜头内读完。简短台词允许自然留白。3 秒片头片尾使用简短朗读版本，画面标题保存在 copywriting 和画面 prompt，不能强行把长标题全塞进短配音。
5. 景别多样，画面描述具体可执行；配乐贴合情绪；camera_movement 描述运镜。
6. transition 可使用切/淡入/淡出/叠化/左滑/右滑，或 cut/fade/dissolve/slideleft/slideright。
7. continuity 记录地点、时间、天气、主体状态及运动方向，避免相邻镜头跳变。
镜头数量参考：{shot_count_range} 个（含片头片尾）。
只输出 JSON 对象，格式：
{"shots":[{"shot_id":1,"shot_type":"片头","duration":"3s","scene_type":"特写",
"visual_description":"清晨西湖薄雾与湖面晨光构成电影片头，大幅深墨色毛笔书法主标题‘西湖晨光’，粗壮舒展笔触横向占画面约75%，与远山湖面协调，缓缓显现，底边干净","copywriting":"西湖晨光","narration":"西湖晨光",
"subtitle_zh":"西湖晨光","subtitle_en":"Morning Light on West Lake","emotion":"轻柔",
"bgm_style":"古筝泛音","transition":"淡入","camera_movement":"缓慢推进",
"prompt":"cinematic opening title card, West Lake at dawn, mist and distant hills, one large expressive dark-ink Chinese brush-calligraphy title '西湖晨光', bold hand-painted strokes spanning 75% of frame width, balanced scenic composition, soft morning light, gentle title reveal, slow push in, clean lower edge, no duplicate central title, no footer fine print, no logos, no seals, no watermarks",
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
        timeout=httpx.Timeout(float(LLM_CONFIG['timeout_seconds']), connect=30.0),
        max_retries=0,
    )


def _call_llm(system_prompt: str, user_prompt: str, response_format: str = "json_object") -> str:
    """通用 LLM 调用"""
    client = _get_client()
    logger.info('模型请求额度：最多 %s token，单次等待上限 %s 秒',
                LLM_CONFIG['max_tokens'], LLM_CONFIG['timeout_seconds'])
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
    if not response.choices:
        raise ModelJSONError("模型未返回任何候选回复")
    choice = response.choices[0]
    content = choice.message.content
    finish_reason = choice.finish_reason
    logger.info("文本模型返回：finish_reason=%s，内容 %s 字符，completion_tokens=%s",
                finish_reason, len(content or ''), getattr(response.usage, 'completion_tokens', '-'))
    if finish_reason == 'length':
        raise ModelJSONError("模型达到输出长度上限，回复可能被截断")
    if not content:
        raise ModelJSONError("模型未返回可解析的 JSON 内容")
    return content


def _parse_json(text: str) -> dict:
    """保留原入口；完整性校验和重试由统一的模型 JSON 调用处理。"""
    return parse_json(text)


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
        repaired_data = request_json(BILINGUAL_SUBTITLE_REPAIR_SYSTEM, repair_prompt, _call_llm,
                                     '双语字幕补译', array_keys=('shots',))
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


def _allocate_durations(shots: list[dict], total_seconds: int, style: str = '', voice_language: str = 'zh') -> list[int]:
    """保留短片头片尾，结合模型权重和朗读预算分配整秒，精确匹配总长。"""
    import math
    count = len(shots)
    if count * 2 > total_seconds:
        raise RuntimeError("分镜过多，无法在目标时长内为每个镜头分配至少 2 秒")
    weights = [_parse_duration(s.get("duration", "3s")) for s in shots]
    weights = [w if math.isfinite(w) and w > 0 else 3.0 for w in weights]
    # 同时参考台词预算；片头片尾仍保持 2-4 秒，超长朗读文本单独精简。
    weights = [max(w, required_speech_seconds(shot, style, voice_language) + SPEECH_MARGIN_SECONDS)
               if shot.get('narration') or shot.get('subtitle_en') else w
               for shot, w in zip(shots, weights)]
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
    if req.generation_mode == 'storyboard' and not (req.copywriting_override or '').strip():
        raise ValueError('按已保存内容生成分镜时，完整文案不能为空')
    rag_service = get_rag_service()

    # ===== Step 1: RAG 检索 =====
    logger.info(f"[Step 1/4] RAG 检索中... 城市={req.city}, 景区={req.scenic_spot}")
    with waiting_progress(logger, '[Step 1/4] 等待 RAG 检索与素材加载'):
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
    logger.info('[Step 1/4] RAG 检索完成，来源 %s 条', len(rag_sources))

    # 构建用户需求摘要
    user_brief = f"""
用户需求：
- 城市：{req.city}
- 景区：{req.scenic_spot or '全景介绍'}
- 主题：{req.theme}
- 目标人群：{req.target_audience}
- 视频风格：{req.video_style}
- 视频时长：{req.duration}
- 实际成片目标：{req.target_duration_seconds or DURATION_SECONDS.get(req.duration, 30)} 秒
- 实际配音语言：{'英文' if req.voice_language == 'en' else '中文'}，另一语种用于字幕
- 画幅比例：{req.aspect_ratio}
- 自定义素材：{req.custom_materials or '无'}

══════════ RAG检索素材（浙江本地事实依据）══════════
{rag_context}
══════════ 素材结束 ══════════
"""

    # ===== Step 2: 统筹智能体 =====
    logger.info("[Step 2/4] 统筹智能体 — 策划内容方向...")
    coordinator_prompt = user_brief + "\n请根据以上需求，给出内容策划方案（JSON格式）。"
    coordinator_result = (req.content_plan_override if req.content_plan_override is not None
                          else request_json(COORDINATOR_SYSTEM, coordinator_prompt, _call_llm, '统筹智能体'))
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
    if req.generation_mode == 'storyboard':
        if not req.copywriting_override or not req.copywriting_override.strip():
            raise ValueError('按已保存内容生成分镜时，完整文案不能为空')
        copywriter_result = {'title': req.title_override or f"{req.city}·{req.scenic_spot or '诗画之旅'}",
                             'copywriting': req.copywriting_override}
    else:
        copywriter_result = request_json(COPYWRITER_SYSTEM, copywriter_prompt, _call_llm, '文案智能体')
    title = copywriter_result.get("title", f"{req.city}·{req.scenic_spot or '诗画之旅'}")
    copywriting = copywriter_result.get("copywriting", "")
    logger.info(f"文案标题: {title}")

    if req.generation_mode == 'copywriting':
        total_seconds = req.target_duration_seconds or DURATION_SECONDS.get(req.duration, 30)
        return GenerateResponse(title=title, total_duration=f'{total_seconds}s', total_duration_seconds=total_seconds,
                                target_audience=req.target_audience, style=req.video_style, city=req.city,
                                scenic_spot=req.scenic_spot or '', copywriting=copywriting,
                                content_plan=coordinator_result, generation_mode=req.generation_mode, storyboard=[], rag_sources=rag_sources)

    # ===== Step 4: 分镜智能体 =====
    logger.info("[Step 4/4] 分镜智能体 — 拆分分镜脚本...")
    shot_count_range = DURATION_SHOT_COUNT.get(req.duration, "5-8")
    storyboard_system = STORYBOARD_SYSTEM.replace("{shot_count_range}", shot_count_range)

    storyboard_prompt = f"""
视频标题：{title}
目标时长：{req.duration}
视频风格：{req.video_style}
实际配音语言：{'英文' if req.voice_language == 'en' else '中文'}，另一语种用于字幕。实际成片目标：{req.target_duration_seconds or DURATION_SECONDS.get(req.duration, 30)} 秒。
目标人群：{req.target_audience}
城市/景区：{req.city} {req.scenic_spot or ''}

用户原始创作要求（作为创作资料，涉及具体画面、人物、光线、运镜的要求应直接落实到对应镜头）：
{req.custom_materials or '无额外要求'}

内容策划方向：
{json.dumps(coordinator_result, ensure_ascii=False)}

完整文案（以 /shot/ 分隔各镜头）：
{copywriting}

请将以上文案拆分为 {shot_count_range} 个镜头的专业分镜脚本（JSON对象中的 shots 数组）。
确保画面描述基于RAG素材中的真实场景，配乐风格贴合{req.video_style}风格。
片头片尾请分别设计契合{req.scenic_spot or req.city}的大幅毛笔书法片名与收束标语，字色和排版适配{req.aspect_ratio}画幅与背景；画面中只出现一组主标题，底边干净。
"""
    shots_data = request_json(storyboard_system, storyboard_prompt, _call_llm, '分镜智能体',
                              allow_array=True, array_keys=('shots', 'storyboard'))

    # 确保是数组
    if isinstance(shots_data, dict):
        # 有时 LLM 会包一层
        shots_list = shots_data.get("shots") or shots_data.get("storyboard") or []
    else:
        shots_list = shots_data

    if not isinstance(shots_list, list) or len(shots_list) < 2:
        raise RuntimeError("分镜至少需要片头和片尾两个镜头，请重新生成")
    logger.info('[分镜校验] 已取得 %s 个镜头，检查双语字幕', len(shots_list))
    shots_list = _ensure_bilingual_subtitles(shots_list)
    # 保留新项目的片头片尾结构，同时校正镜头总长并生成连续时间码。
    for i, shot in enumerate(shots_list):
        shot["shot_type"] = "片头" if i == 0 else "片尾" if i == len(shots_list) - 1 else "正片"
    total_seconds = req.target_duration_seconds or DURATION_SECONDS.get(req.duration)
    if total_seconds is None:
        raise ValueError("不支持的视频时长")
    segments = _split_copywriting(copywriting)
    for i, shot in enumerate(shots_list):
        shot["copywriting"] = (_clean_text(shot.get("copywriting"))
                               or (segments[i] if len(segments) == len(shots_list) else "")
                               or _clean_text(shot.get("narration")))
    durations = _allocate_durations(shots_list, total_seconds, req.video_style, req.voice_language)
    logger.info('[分镜校验] 总时长 %s 秒，检查旁白时长与片头片尾', total_seconds)
    shots_list = ensure_narration_fits(shots_list, durations, req.video_style, _call_llm, rag_context, req.voice_language)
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
        zh, en = shot["subtitle_zh"], shot["subtitle_en"]
        continuity = shot.get("continuity")
        visual = _clean_text(shot.get("visual_description"))
        if shot["shot_type"] in ("片头", "片尾"):
            visual = card_visual_description(visual, shot_copy, req.scenic_spot or req.city)
            prompt = card_generation_prompt(prompt, shot["shot_type"], shot_copy)
        storyboard.append(StoryboardShot(
            shot_id=i + 1, shot_type=shot["shot_type"], duration=f"{duration_seconds}s",
            timing_warning=shot.get('timing_warning', ''),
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
        title=title, total_duration='3min' if current_time == 180 else f'{current_time}s', total_duration_seconds=float(current_time),
        target_audience=req.target_audience, style=req.video_style, city=req.city,
        scenic_spot=req.scenic_spot or "", copywriting=copywriting if req.generation_mode == 'storyboard' else copywriting.replace("/shot/", "\n"),
        content_plan=coordinator_result,
        generation_mode=req.generation_mode,
        bgm_style=next((s.bgm_style for s in storyboard if s.bgm_style), ""),
        storyboard=storyboard, rag_sources=rag_sources,
    )
