import logging
import os
import tempfile
import time
import unittest
from pathlib import Path

from backend.progress_logging import QuietPollingFilter, RetainedRotatingFileHandler, uvicorn_log_config


class LoggingPolicyTest(unittest.TestCase):
    def access_record(self, route, status, method='GET'):
        return logging.LogRecord('uvicorn.access', logging.INFO, __file__, 1,
            '%s - "%s %s HTTP/%s" %d', ('127.0.0.1', method, route, '1.1', status), None)

    def test_successful_health_polling_is_silent_but_failures_remain(self):
        quiet = QuietPollingFilter()
        self.assertFalse(quiet.filter(self.access_record('/api/health', 200)))
        self.assertFalse(quiet.filter(self.access_record('/api/health?refresh=1', 200)))
        self.assertTrue(quiet.filter(self.access_record('/api/health', 500)))
        self.assertTrue(quiet.filter(self.access_record('/api/generate', 200, 'POST')))
        self.assertTrue(quiet.filter(self.access_record('/api/generate', 500, 'POST')))
        self.assertTrue(quiet.filter(logging.LogRecord('uvicorn.error', logging.ERROR,
            __file__, 1, '连接失败', (), None)))

    def test_uvicorn_configuration_does_not_mutate_global_defaults(self):
        from uvicorn.config import LOGGING_CONFIG
        config = uvicorn_log_config()
        self.assertIn('quiet_polling', config['handlers']['access']['filters'])
        self.assertNotIn('quiet_polling', LOGGING_CONFIG.get('filters', {}))

    def test_chinese_logs_and_oversized_record_obey_byte_limit(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'progress.log'
            handler = RetainedRotatingFileHandler(path, 512, 3, 7)
            handler.setFormatter(logging.Formatter('%(message)s'))
            try:
                for _ in range(30):
                    handler.emit(logging.LogRecord('test', logging.INFO, __file__, 1, '中文任务进度' * 12, (), None))
                handler.emit(logging.LogRecord('test', logging.ERROR, __file__, 1, '连接失败' * 1000, (), None))
            finally:
                handler.close()
            files = list(Path(directory).glob('progress.log*'))
            self.assertLessEqual(len(files), 4)
            for file in files:
                self.assertLessEqual(file.stat().st_size, 512)
                file.read_text(encoding='utf-8')
            self.assertIn('已截断', path.read_text(encoding='utf-8'))

    def test_only_expired_numbered_backups_are_removed(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'progress.log'
            expired = Path(str(path) + '.1')
            fresh = Path(str(path) + '.2')
            unrelated = Path(str(path) + '.notes')
            for file in (expired, fresh, unrelated):
                file.write_text('保留边界', encoding='utf-8')
            old = time.time() - 8 * 86400
            os.utime(expired, (old, old))
            os.utime(unrelated, (old, old))
            handler = RetainedRotatingFileHandler(path, 512, 3, 7)
            handler.close()
            self.assertFalse(expired.exists())
            self.assertTrue(fresh.exists())
            self.assertTrue(unrelated.exists())


if __name__ == '__main__':
    unittest.main()
