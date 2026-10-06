"""阶段二进度同时写到运行窗口和 UTF-8 文件，任务编号贯穿工作线程。"""
import logging
import os
import sys
import threading
import time
from contextlib import contextmanager
from contextvars import ContextVar, copy_context
from pathlib import Path


REQUEST_ID = ContextVar('stage2_request_id', default='-')
PROGRESS_LOG = Path(os.environ.get('STAGE2_PROGRESS_LOG',
    str(Path(__file__).resolve().parents[2] / 'logs' / 'stage2.progress.log')))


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
        for handler in (logging.StreamHandler(sys.stdout), logging.FileHandler(path, encoding='utf-8')):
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
