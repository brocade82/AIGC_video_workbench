"""阶段二旁白时间预算：按语速估算并校验，不替代实际 TTS 音频检测。"""
import json
import logging
import math
import re
from backend.llm_json import request_json


logger = logging.getLogger(__name__)


SPEECH_MARGIN_SECONDS = 0.5
MAX_ESTIMATED_TEMPO = 1.35
SOFT_ESTIMATED_TEMPO = 1.15
ESTIMATE_TOLERANCE_SECONDS = 0.2
REPAIR_SYSTEM = """你是影视分镜旁白编辑。只修正输入中超时或缺失的实际朗读文本，并同步中英文字幕。
保持原来的地点、事实、情绪与文案含义，不添加新事实；使用完整自然的短句，不机械截断。
超时台词精简；缺失台词根据已有文案、画面描述和给定事实素材补足自然的表达，不复读凑字，不添加新景点或历史事实。简短台词可以保留，不强求填满镜头。
片头片尾的画面完整标题由 copywriting 保存，旁白可只读简短片名或落款，不必朗读完整长标题。
以 voice_language 指定的实际配音语言及 max_speech_seconds 为主要预算，字数上限仅供参考。标点停顿、数字读法和英文缩写逐字母朗读也占用时间。另一种语言是字幕，优先保证翻译准确，不要求两种语言同时读满或读完。narration 与 subtitle_zh 使用相同中文句子；subtitle_en 是其准确的英文翻译。
禁止修改镜头数量、类型、画面文案、提示词或时长。只返回 JSON：
{"shots":[{"repair_id":0,"narration":"精简中文旁白","subtitle_zh":"精简中文旁白","subtitle_en":"Short English narration"}]}
"""


def _rates(style: str) -> tuple[float, float]:
    slow = any(word in str(style) for word in ('抒情', '舒缓', '水墨', '温柔', '唯美', '慢'))
    return (3.5, 2.1) if slow else (4.0, 2.4)


def estimate_speech_seconds(text: str, style: str = '') -> float:
    text = str(text or '').strip()
    if not text:
        return 0.0
    chinese_rate, english_rate = _rates(style)
    chinese = len(re.findall(r'[\u3400-\u9fff]', text))
    digits = sum(len(item) for item in re.findall(r'\d+', text))
    words = re.findall(r"[A-Za-z]+(?:['’-][A-Za-z]+)*", text)
    english_units = sum(len(word) if word.isupper() and len(word) > 1 else 1 for word in words)
    pauses = len(re.findall(r'[,，;；:：.!?。！？…]', text)) * 0.12
    return (chinese + digits) / chinese_rate + english_units / english_rate + pauses


def required_speech_seconds(shot: dict, style: str = '', voice_language: str = 'zh') -> float:
    return estimate_speech_seconds(shot.get('subtitle_en') if voice_language == 'en'
                                   else shot.get('narration'), style)


def _tail_seconds(shot: dict) -> float:
    return 1.0 if shot.get('shot_type') in ('片头', '片尾') else SPEECH_MARGIN_SECONDS


def _issue(shot: dict, seconds: int, style: str, voice_language: str, index: int) -> dict:
    speech = required_speech_seconds(shot, style, voice_language)
    available = max(0.0, seconds - _tail_seconds(shot))
    reason = 'missing' if speech <= 0 else 'too_long'
    language = '英文' if voice_language == 'en' else '中文'
    message = (f'第 {index + 1} 个分镜缺少{language}旁白' if reason == 'missing' else
               f'第 {index + 1} 个分镜（{language}）预计朗读 {speech:.2f} 秒，可用 {available:.2f} 秒')
    return {'sceneNo': index + 1, 'language': voice_language, 'reason': reason,
            'estimatedSpeechSeconds': round(speech, 2), 'availableSeconds': round(available, 2),
            'plannedSeconds': seconds, 'message': message}


class NarrationBudgetError(RuntimeError):
    def __init__(self, issues: list[dict]):
        self.issues = issues
        super().__init__('；'.join(item['message'] for item in issues)
                         + '。全片时间协调和台词修正后仍不足，请精简上述旁白或增加目标时长。')

    def detail(self) -> dict:
        return {'code': 'NARRATION_TIMING_BUDGET', 'message': str(self), 'issues': self.issues}


def _timing_issue(shot: dict, seconds: int, style: str, voice_language: str = 'zh', tempo: float = 1.0) -> str:
    speech = required_speech_seconds(shot, style, voice_language)
    if speech <= 0:
        return 'missing'
    if speech > max(0, seconds - _tail_seconds(shot)) * tempo + ESTIMATE_TOLERANCE_SECONDS:
        return 'too_long'
    return ''


def _redistribute(shots: list[dict], durations: list[int], style: str, voice_language: str,
                  tempo: float = 1.0, keep_short_cards: bool = True) -> bool:
    """只借用其他镜头的空闲时间；整秒分配，目标总长和镜头顺序保持不变。"""
    minimum = [max(2, math.ceil(max(0, required_speech_seconds(s, style, voice_language)
                                  - ESTIMATE_TOLERANCE_SECONDS) / tempo + _tail_seconds(s)))
               for s in shots]
    if sum(minimum) > sum(durations):
        return False
    if keep_short_cards and any(m > 4 for s, m in zip(shots, minimum)
                               if s.get('shot_type') in ('片头', '片尾')):
        return False
    fitted = [max(d, m) for d, m in zip(durations, minimum)]
    extra = sum(fitted) - sum(durations)
    while extra:
        donor = max(range(len(fitted)), key=lambda i: fitted[i] - minimum[i])
        fitted[donor] -= 1
        extra -= 1
    if fitted != durations:
        logger.info('[旁白时长协调] %s -> %s 秒，实际配音=%s，总长不变', durations, fitted, voice_language)
        durations[:] = fitted
    return True


def _with_warnings(shots: list[dict], durations: list[int], style: str, voice_language: str) -> list[dict]:
    for i, (shot, seconds) in enumerate(zip(shots, durations)):
        speech = required_speech_seconds(shot, style, voice_language)
        available = max(0.1, seconds - _tail_seconds(shot))
        warnings = []
        if shot.get('shot_type') == '正片' and speech < available * 0.35:
            warnings.append('旁白较短，保留自然语速与画面留白，可在分镜工作台补充台词')
        if speech > available:
            warnings.append('预计旁白略超镜头预算，将按实际配音时长协调，完整台词保留')
        other = shot.get('subtitle_zh') if voice_language == 'en' else shot.get('subtitle_en')
        if estimate_speech_seconds(other, style) > available * 1.35:
            warnings.append('另一语种字幕较长，建议精简翻译或在预览中确认阅读节奏')
        shot['timing_warning'] = '；'.join(warnings)
        if warnings:
            logger.warning('[旁白预算提醒] 镜头 %s，实际配音=%s：%s', i + 1, voice_language, shot['timing_warning'])
    return shots


def ensure_narration_fits(shots: list[dict], durations: list[int], style: str, call_llm,
                         fact_context: str = '', voice_language: str = 'zh') -> list[dict]:
    """校验实际朗读语种；可修改 durations 以协调全片，短台词只提醒。"""
    if voice_language not in ('zh', 'en'):
        raise ValueError('配音语言只支持中文或英文')
    if not shots or len(shots) != len(durations) or any(type(d) is not int or d < 2 for d in durations):
        raise ValueError('分镜与时长预算不一致，镜头至少需要 2 秒')
    result = [dict(shot) for shot in shots]
    for attempt in range(3):
        _redistribute(result, durations, style, voice_language)
        invalid = [i for i, (shot, seconds) in enumerate(zip(result, durations))
                   if _timing_issue(shot, seconds, style, voice_language)]
        if invalid:
            _redistribute(result, durations, style, voice_language, SOFT_ESTIMATED_TEMPO)
            invalid = [i for i, (shot, seconds) in enumerate(zip(result, durations))
                       if _timing_issue(shot, seconds, style, voice_language, SOFT_ESTIMATED_TEMPO)]
        if not invalid:
            logger.info('[旁白时长校验] %s 个镜头全部通过', len(result))
            return _with_warnings(result, durations, style, voice_language)
        if attempt == 2:
            _redistribute(result, durations, style, voice_language, MAX_ESTIMATED_TEMPO, keep_short_cards=False)
            invalid = [i for i, (shot, seconds) in enumerate(zip(result, durations))
                       if _timing_issue(shot, seconds, style, voice_language, MAX_ESTIMATED_TEMPO)]
            if not invalid:
                return _with_warnings(result, durations, style, voice_language)
            raise NarrationBudgetError([_issue(result[i], durations[i], style, voice_language, i) for i in invalid])
        chinese_rate, english_rate = _rates(style)
        logger.info('[旁白时长校验] 镜头 %s 需要调整，开始第 %s/2 轮台词修正',
                    '、'.join(str(i + 1) for i in invalid), attempt + 1)
        requests = []
        for i in invalid:
            shot, seconds = result[i], durations[i]
            available = max(0.5, seconds - _tail_seconds(shot) - 0.15)
            issue = _issue(shot, seconds, style, voice_language, i)
            logger.info('[旁白预算详情] %s，问题=%s', issue['message'], issue['reason'])
            requests.append({
                'repair_id': i, 'shot_type': shot.get('shot_type'), 'duration_seconds': seconds,
                'voice_language': voice_language, 'max_speech_seconds': available,
                'timing_issue': issue['reason'],
                'estimated_speech_seconds': issue['estimatedSpeechSeconds'],
                'min_chinese_characters': 1, 'min_english_words': 1,
                'max_chinese_characters': max(1, int(available * chinese_rate)),
                'max_english_words': max(1, int(available * english_rate)),
                'copywriting': shot.get('copywriting'), 'narration': shot.get('narration'),
                'visual_description': shot.get('visual_description'),
                'subtitle_zh': shot.get('subtitle_zh'), 'subtitle_en': shot.get('subtitle_en'),
            })
        payload = request_json(REPAIR_SYSTEM,
                               json.dumps({'shots': requests, 'fact_context': fact_context}, ensure_ascii=False),
                               call_llm, '旁白时长修正', array_keys=('shots',))
        repairs = payload.get('shots', []) if isinstance(payload, dict) else []
        if not isinstance(repairs, list):
            repairs = []
        by_id = {item['repair_id']: item for item in repairs
                 if isinstance(item, dict) and type(item.get('repair_id')) is int}
        for i in invalid:
            repaired = by_id.get(i, {})
            narration = repaired.get('narration')
            english = repaired.get('subtitle_en')
            narration = narration.strip() if isinstance(narration, str) else ''
            english = english.strip() if isinstance(english, str) else ''
            candidate = dict(result[i], narration=narration, subtitle_zh=narration, subtitle_en=english)
            previous = required_speech_seconds(result[i], style, voice_language)
            if narration and english and (previous <= 0 or required_speech_seconds(candidate, style, voice_language) <= previous):
                result[i]['narration'] = narration
                result[i]['subtitle_zh'] = narration
                result[i]['subtitle_en'] = english
    return result
