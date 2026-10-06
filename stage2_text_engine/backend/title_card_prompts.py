"""保留模型生成的片头片尾主标题，去除装饰性页脚和虚构品牌标识。"""
import json
import re


LEGACY_BACKGROUND_RULES = (
    "Clean scenic background based on the reference image, uncluttered space near the center. "
    "Only animate the scenery. No added text, titles, subtitles, letters, numbers, logos, "
    "brand marks, seals, QR codes, watermarks, credits or footer fine print."
)
LEGACY_CARD_RULES = (
    "Use a designed cinematic title card with one prominent main title at the center. "
    "Keep the lower edge clean. No footer fine print, decorative subtitles, extra English lines, "
    "logos, brand marks, seals, QR codes, anti-counterfeit codes, copyright credits or watermarks."
)
CARD_RULES = (
    "Use a scenic cinematic title card with one large expressive Chinese brush-calligraphy title block. "
    "Make the title the visual focus, spanning roughly 65-85% of the available frame width with bold "
    "hand-painted strokes, readable spacing and safe margins. Adapt the lettering, composition and ink "
    "color to this destination and the scene lighting; use white, ivory or dark ink for strong contrast. "
    "Keep long titles large by arranging them into two balanced lines in the same title block. "
    "Render the main title only once, integrated with the scenery. No small regular-font central title "
    "or duplicate text layer. Keep the lower edge clean. No footer fine print, decorative subtitles, "
    "extra English lines, logos, brand marks, seals, QR codes, anti-counterfeit codes, copyright credits "
    "or watermarks."
)
CARD_VISUAL_RULES = (
    '大幅毛笔书法主标题作为画面视觉主体，粗壮笔触和舒展字形，'
    '约占可用画面宽度的65%-85%，按景点气质和背景明暗搭配字色与构图，'
    '长标题在同一标题区分成两行并保持大字号，主标题只呈现一组，底边干净'
)
_QUOTED = re.compile(r'"[^"\r\n]*"|“[^”\r\n]*”|‘[^’\r\n]*’|「[^」\r\n]*」|『[^』\r\n]*』|(?<!\w)\x27[^\x27\r\n]*\x27')
_MAIN_TITLE = re.compile(r'\btitle\b|\btext[\s_-]+overlay\b|主标题|片名|落款', re.I)
_FOOTER = re.compile(
    r"\b(?:subtitles?|captions?|logos?|branding|brand|watermarks?|credits?|emblems?|seals?|"
    r"signature|copyright|qr\s*codes?|fine\s*print|small\s*print|footer|anti[- ]?counterfeit)\b"
    r"|底部|下方|小字|页脚|字幕|英文装饰|品牌|标识|徽标|商标|防伪|二维码|水印|印章|署名|版权|logo|[©®™]",
    re.I,
)
_BACKGROUND_ONLY = re.compile(
    r"clean scenic background|only animate the scenery|no (?:added )?(?:text|titles|letters|numbers)\b"
    r"|无文字|无字|纯背景|仅生成背景", re.I,
)


def _clauses(text: str) -> list[str]:
    """引号内的逗号属于标题内容，不能拆成单独的装饰文字指令。"""
    parts, start, closing = [], 0, None
    pairs = {'"': '"', "'": "'", '“': '”', '‘': '’', '「': '」', '『': '』'}
    for i, char in enumerate(text):
        if closing:
            if char == closing and (i == 0 or text[i - 1] != '\\'):
                closing = None
        elif char in pairs and not (char == "'" and i and text[i - 1].isalnum()):
            closing = pairs[char]
        elif char in ',，;；。\n' or (char == '.' and (i + 1 == len(text) or text[i + 1].isspace())):
            parts.append(text[start:i].strip(' .:：'))
            start = i + 1
    parts.append(text[start:].strip(' .:：'))
    return parts


def clean_card_description(value: str) -> str:
    text = (str(value or '').replace(LEGACY_BACKGROUND_RULES, '')
            .replace(LEGACY_CARD_RULES, '').replace(CARD_RULES, '').replace(CARD_VISUAL_RULES, ''))
    text = re.sub(r'\bbrand[\s_-]+card\b', 'title card', text, flags=re.I)
    masked = _QUOTED.sub(lambda match: ' ' * len(match.group()), text)
    cuts = [match.start() for match in re.finditer(
        r'\band\s+(?=(?:subtitles?|brand|logos?|footer)\b)', masked, re.I)]
    for index in reversed(cuts):
        text = text[:index] + ';' + text[index:]
    return ', '.join(part for part in _clauses(text)
                     if part and not _FOOTER.search(_QUOTED.sub('', part))
                     and not _BACKGROUND_ONLY.search(_QUOTED.sub('', part)))


def _align_main_title(clean: str, title: str) -> str:
    """让旧提示词中引用的主标题与当前分镜文案一致，避免模型生成两种片名。"""
    if not title:
        return clean
    return ', '.join(_QUOTED.sub(lambda _: json.dumps(title, ensure_ascii=False), part)
                     if _MAIN_TITLE.search(_QUOTED.sub('', part)) else part
                     for part in _clauses(clean))


def card_visual_description(value: str, title: str, destination: str = '') -> str:
    """分镜工作台也显示明确的大字设计；景物、运镜和标题内容由分镜模型决定。"""
    clean = clean_card_description(value)
    if not clean:
        clean = f'{destination or "当前景点"}的真实风景与电影感标题卡协调构图'
    title = re.sub(r'[\r\n]+', ' ', str(title or '')).strip()
    clean = _align_main_title(clean, title)
    if title and title not in clean:
        clean += ', 主标题' + json.dumps(title, ensure_ascii=False)
    return clean + '。' + CARD_VISUAL_RULES


def card_generation_prompt(value: str, shot_type: str, title: str) -> str:
    clean = clean_card_description(value)
    prefix = 'cinematic opening title card' if shot_type == '片头' else 'cinematic ending title card'
    if not re.search(r'\b(?:title[\s_-]+card|(?:opening|closing|ending|end) card)\b', clean, re.I):
        clean = prefix + (', ' + clean if clean else ', destination scenery, expressive brush calligraphy, soft light')
    title = re.sub(r'[\r\n]+', ' ', str(title or '')).strip()
    clean = _align_main_title(clean, title)
    if title and title not in clean:
        clean += ', centered main Chinese title ' + json.dumps(title, ensure_ascii=False)
    return clean + '. ' + CARD_RULES
