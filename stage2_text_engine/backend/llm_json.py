"""校验完整的模型 JSON；格式损坏时有限重试，不拼接残缺分镜。"""
import json
import logging
import re
import time

from backend.progress_logging import waiting_progress


logger = logging.getLogger(__name__)
MAX_JSON_ATTEMPTS = 3


class ModelJSONError(RuntimeError):
    """模型回复为空、截断或结构不符合要求，可重新请求。"""


def parse_json(text):
    text = str(text or '').strip().lstrip('\ufeff')
    if text.startswith('```'):
        text = re.sub(r'^```(?:json)?\s*', '', text, flags=re.IGNORECASE)
        text = re.sub(r'\s*```$', '', text)
    # 只接收完整 JSON，缺引号/括号时绝不补上后当成成功结果。
    return json.loads(text)


def request_json(system_prompt, user_prompt, call_llm, stage, *,
                 allow_array=False, array_keys=(), max_attempts=MAX_JSON_ATTEMPTS):
    last_error = ''
    for attempt in range(1, max_attempts + 1):
        prompt = user_prompt
        if attempt > 1:
            prompt += (
                '\n\n上一次回复不是完整有效的 JSON，请重新输出全部结果。'
                '仅输出 JSON，不要 Markdown 或解释；所有字符串和括号必须正确闭合、转义。'
                '保持本步骤要求的完整结构和全部字段；'
                '分镜结果必须保留原定镜头数量、片头片尾和双语字幕；'
                '可精简画面及提示词描述，避免输出截断。'
                f'解析反馈：{last_error}。')
        logger.info('%s：请求模型（第 %s/%s 次）', stage, attempt, max_attempts)
        started = time.monotonic()
        raw = ''
        try:
            with waiting_progress(logger, f'{stage}：等待模型回复（第 {attempt} 次）'):
                raw = call_llm(system_prompt, prompt)
            payload = parse_json(raw)
            if not isinstance(payload, dict) and not (allow_array and isinstance(payload, list)):
                raise ModelJSONError('根节点必须是 JSON 对象' + ('或数组' if allow_array else ''))
            if array_keys:
                items = payload if isinstance(payload, list) else next(
                    (payload[key] for key in array_keys if isinstance(payload.get(key), list)), None)
                if not isinstance(items, list) or any(not isinstance(item, dict) for item in items):
                    raise ModelJSONError('缺少有效的 ' + '/'.join(array_keys) + ' 对象数组')
            logger.info('%s：JSON 校验通过，用时 %.1f 秒', stage, time.monotonic() - started)
            return payload
        except (json.JSONDecodeError, ModelJSONError) as error:
            # 错误摘要不记录模型原文、提示词或凭据。
            last_error = str(error)
            action = '将重新请求完整结果' if attempt < max_attempts else '已达到重试上限'
            logger.warning('%s：JSON 校验失败（第 %s/%s 次，回复 %s 字符）：%s；%s',
                           stage, attempt, max_attempts, len(raw or ''), last_error, action)
    raise RuntimeError(f'{stage}连续 {max_attempts} 次未返回有效的完整 JSON，已停止本次生成：{last_error}')
