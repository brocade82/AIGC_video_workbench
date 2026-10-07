"""阶段二进度同时写到运行窗口和 UTF-8 文件，任务编号贯穿工作线程。"""
import logging
import json
from logging.handlers import RotatingFileHandler
import os
import sys
import threading
import time
from contextlib import contextmanager
from contextvars import ContextVar, copy_context
from pathlib import Path
from datetime import datetime, timedelta, timezone
from copy import deepcopy


REQUEST_ID = ContextVar('stage2_request_id', default='-')
PROGRESS_LOG = Path(os.environ.get('STAGE2_PROGRESS_LOG',
    str(Path(__file__).resolve().parents[2] / 'logs' / 'stage2.progress.log')))


def log_settings():
    path = Path(__file__).resolve().parents[2] / 'scripts' / 'workbench-log-settings.json'
    defaults = dict(maxFileMegabytes=20, backupCount=5, retentionDays=7)
    if path.exists():
        defaults.update(json.loads(path.read_text(encoding='utf-8-sig')))
    for field in ('maxFileMegabytes', 'backupCount', 'retentionDays'):
        if int(defaults[field]) < 1:
            raise ValueError(f'日志配置无效：{field}')
    return defaults


class RetainedRotatingFileHandler(RotatingFileHandler):
    def __init__(self, filename, max_bytes, backup_count, retention_days):
        self.retention_days = retention_days
        super().__init__(filename, maxBytes=max_bytes, backupCount=backup_count, encoding='utf-8')
        self.remove_expired_backups()
        self.next_cleanup = time.monotonic() + 60

    def remove_expired_backups(self):
        path = Path(self.baseFilename)
        cutoff = (datetime.now(timezone.utc) - timedelta(days=self.retention_days)).timestamp()
        for backup in path.parent.glob(path.name + '.*'):
            if not backup.name.removeprefix(path.name + '.').isdigit():
                continue
            try:
                if backup.stat().st_mtime < cutoff:
                    backup.unlink()
            except (FileNotFoundError, PermissionError):
                pass

    def doRollover(self):
        super().doRollover()
        self.remove_expired_backups()

    def shouldRollover(self, record):
        # RotatingFileHandler counts characters by default; use UTF-8 bytes for Chinese logs.
        if self.stream is None:
            self.stream = self._open()
        return self.stream.tell() + len((self.format(record) + '\n').encode('utf-8')) > self.maxBytes

    def emit(self, record):
        if time.monotonic() >= self.next_cleanup:
            self.remove_expired_backups()
            self.next_cleanup = time.monotonic() + 60
        if len((self.format(record) + '\n').encode('utf-8')) > self.maxBytes:
            record = logging.makeLogRecord(record.__dict__.copy())
            record.msg = record.getMessage()[:max(0, (self.maxBytes - 256) // 4)] + ' [单条日志过长，已截断]'
            record.args = ()
        super().emit(record)


class QuietPollingFilter(logging.Filter):
    def filter(self, record):
        if not isinstance(record.args, tuple) or len(record.args) != 5:
            return True
        _, method, route, _, status = record.args
        route = str(route).split('?', 1)[0].rstrip('/')
        if method != 'GET' or route not in ('/api/health', '/api/materials', '/api/options'):
            return True
        return not 200 <= int(status) < 300


def uvicorn_log_config():
    from uvicorn.config import LOGGING_CONFIG
    config = deepcopy(LOGGING_CONFIG)
    config.setdefault('filters', {})['quiet_polling'] = {'()': QuietPollingFilter}
    config['handlers']['access']['filters'] = ['quiet_polling']
    return config


class ProgressContextFilter(logging.Filter):
    def filter(self, record):
        record.request_id = REQUEST_ID.get()
        return True


def configure_progress_logging(log_file=PROGRESS_LOG):
    """不依赖 basicConfig；第三方库先配置 root logger 也不影响进度显示。"""
    logger = logging.getLogger('backend')
    logger.setLevel(logging.INFO)
    logger.propagate = False
    if not any(getattr(handler, '_stage2_progress', False) for handler in logger.handlers):
        path = Path(log_file)
        path.parent.mkdir(parents=True, exist_ok=True)
        formatter = logging.Formatter(
            '%(asctime)s [%(levelname)s] [PID=%(process)d] [任务=%(request_id)s] %(message)s')
        settings = log_settings()
        file_handler = RetainedRotatingFileHandler(path, int(settings['maxFileMegabytes']) * 1024 * 1024,
            int(settings['backupCount']), int(settings['retentionDays']))
        for handler in (logging.StreamHandler(sys.stdout), file_handler):
            handler._stage2_progress = True
            handler.setFormatter(formatter)
            handler.addFilter(ProgressContextFilter())
            logger.addHandler(handler)
    return logger


@contextmanager
def waiting_progress(logger, label, interval=15.0):
    """耗时操作等待期间定期显示当前步骤，不改变模型调用或阻塞主线程。"""
    stopped = threading.Event()
    started = time.monotonic()
    context = copy_context()

    def report():
        while not stopped.wait(interval):
            logger.info('%s，仍在等待，已用时 %.0f 秒', label, time.monotonic() - started)

    worker = threading.Thread(target=lambda: context.run(report), daemon=True)
    worker.start()
    try:
        yield
    finally:
        stopped.set()
        worker.join(timeout=1)
