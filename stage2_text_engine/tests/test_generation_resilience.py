import contextlib
import io
import json
import logging
import socket
import tempfile
import threading
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

from fastapi.testclient import TestClient
from backend import agent, main
from backend.llm_json import ModelJSONError, parse_json, request_json
from backend.narration_budget import ensure_narration_fits
from backend.progress_logging import configure_progress_logging, REQUEST_ID, waiting_progress
from backend.service_guard import Stage2AlreadyRunning, stage2_service_guard


class JSONRecoveryTest(unittest.TestCase):
    def test_large_output_budget_and_long_timeout_reach_model_client(self):
        response = SimpleNamespace(choices=[SimpleNamespace(
            message=SimpleNamespace(content='{"ok":true}'), finish_reason='stop')], usage=None)
        client = Mock()
        client.chat.completions.create.return_value = response
        with patch.object(agent, 'OpenAI', return_value=client) as constructor, \
                patch.dict(agent.LLM_CONFIG, api_key='test-only-key', max_tokens=65536, timeout_seconds=1200):
            self.assertEqual('{"ok":true}', agent._call_llm('JSON', 'test'))
        self.assertEqual(65536, client.chat.completions.create.call_args.kwargs['max_tokens'])
        timeout = constructor.call_args.kwargs['timeout']
        self.assertEqual(1200, timeout.read)
        self.assertEqual(30, timeout.connect)
        self.assertEqual(0, constructor.call_args.kwargs['max_retries'])

    def test_unterminated_reply_is_retried_and_complete_result_is_used(self):
        complete = {'shots': [{'narration': '晨光映湖面', 'subtitle_en': 'Morning light'}]}
        call = Mock(side_effect=['{"shots":[{"narration":"断在这里', json.dumps(complete)])
        with self.assertLogs('backend', level='INFO') as logs:
            result = request_json('分镜 JSON', '原文案', call, '分镜智能体', array_keys=('shots',))
        self.assertEqual(complete, result)
        self.assertEqual(2, call.call_count)
        self.assertIn('原文案', call.call_args.args[1])
        self.assertIn('全部字段', call.call_args.args[1])
        self.assertIn('将重新请求完整结果', '\n'.join(logs.output))
        self.assertIn('JSON 校验通过', '\n'.join(logs.output))
        self.assertNotIn('断在这里', '\n'.join(logs.output))

    def test_repeated_bad_json_stops_with_stage_and_bounded_attempts(self):
        call = Mock(return_value='{"shots":[{"narration":"broken')
        with self.assertRaisesRegex(RuntimeError, '分镜智能体连续 3 次'):
            request_json('s', 'u', call, '分镜智能体', array_keys=('shots',))
        self.assertEqual(3, call.call_count)

    def test_length_finish_reason_rejects_even_parseable_partial_output(self):
        response = SimpleNamespace(choices=[SimpleNamespace(
            message=SimpleNamespace(content='{"shots": []}'), finish_reason='length')], usage=None)
        client = Mock()
        client.chat.completions.create.return_value = response
        with patch.object(agent, '_get_client', return_value=client):
            with self.assertRaisesRegex(ModelJSONError, '输出长度上限'):
                agent._call_llm('s', 'u')

    def test_length_response_can_recover_on_next_request(self):
        call = Mock(side_effect=[ModelJSONError('模型达到输出长度上限'), '{"title":"完整标题"}'])
        self.assertEqual({'title': '完整标题'}, request_json('s', 'u', call, '文案智能体'))
        self.assertEqual(2, call.call_count)

    def test_wrong_root_or_shot_shape_is_retried(self):
        call = Mock(side_effect=['"not an object"', '{"shots":"bad"}', '{"shots":[{}]}'])
        self.assertEqual({'shots': [{}]}, request_json('s', 'u', call, '分镜智能体', array_keys=('shots',)))
        self.assertEqual(3, call.call_count)

    def test_markdown_bom_and_quotes_inside_complete_json_are_preserved(self):
        payload = {'prompt': 'title "西湖", a bracket } and a newline\nwater', 'shots': []}
        self.assertEqual(payload, parse_json('\ufeff```JSON\n' + json.dumps(payload) + '\n```'))
        self.assertEqual([{'x': 1}], request_json('s', 'u', Mock(return_value='[{"x":1}]'),
                                               '分镜智能体', allow_array=True))

    def test_non_format_transport_error_is_not_retried_as_json(self):
        call = Mock(side_effect=ConnectionError('upstream unavailable'))
        with self.assertRaises(ConnectionError):
            request_json('s', 'u', call, '分镜智能体')
        call.assert_called_once()

    def test_narration_repair_also_recovers_from_broken_json(self):
        shot = {'narration': '西湖晨光映入眼帘，湖水轻轻荡开涟漪。' * 5,
                'subtitle_en': 'Morning light across West Lake in a quiet and gentle landscape',
                'shot_type': '片头', 'copywriting': '西湖晨光映入眼帘'}
        call = Mock(side_effect=['{"shots":[{"narration":"bad', json.dumps({'shots': [{
            'repair_id': 0, 'narration': '西湖晨光', 'subtitle_en': 'West Lake dawn'}]})])
        result = ensure_narration_fits([shot], [3], '唯美抒情', call)
        self.assertEqual('西湖晨光', result[0]['narration'])
        self.assertEqual(shot['copywriting'], result[0]['copywriting'])
        self.assertEqual(2, call.call_count)


class ProgressDisplayTest(unittest.TestCase):
    def test_http_pipeline_recovers_storyboard_and_displays_all_steps(self):
        shots = [{'shot_type': role, 'duration': seconds, 'copywriting': text, 'narration': text,
                  'subtitle_zh': text, 'subtitle_en': english, 'visual_description': '西湖清晨'}
                 for role, seconds, text, english in [
                     ('片头', '3s', '西湖晨光', 'West Lake dawn'),
                     ('正片', '9s', '晨光映在西湖湖面，微风轻拂，远处山影与湖水相融。',
                      'Morning light falls across West Lake as distant hills meet the quiet water.'),
                     ('片尾', '3s', '欢迎来杭州', 'Visit Hangzhou')]]
        replies = [json.dumps({'core_angle': '湖光山色', 'key_elements': ['西湖']}),
                   json.dumps({'title': '西湖晨光', 'copywriting': '/shot/'.join(s['copywriting'] for s in shots)}),
                   '{"shots":[{"prompt":"broken', json.dumps({'shots': shots})]
        rag = Mock()
        rag.search_for_generation.return_value = '西湖湖光山色'
        rag.search.return_value = []
        with TestClient(main.app) as client, patch.object(agent, 'get_rag_service', return_value=rag), \
                patch.object(agent, '_call_llm', side_effect=replies) as llm, \
                patch.object(agent, 'get_text_context', return_value=''), \
                patch.object(main, 'get_image_candidates', return_value=[]), \
                patch('backend.pexels_search.get_image_search', side_effect=FileNotFoundError('offline')):
            with self.assertLogs('backend', level='INFO') as logs:
                response = client.post('/api/generate', json={'city': '杭州', 'scenic_spot': '西湖',
                    'theme': '自然风光', 'target_audience': '游客', 'video_style': '唯美抒情', 'duration': '15s'})
        self.assertEqual(200, response.status_code, response.text)
        self.assertEqual('2.1', response.json()['schema_version'])
        self.assertEqual(15, sum(s['duration_seconds'] for s in response.json()['storyboard']))
        self.assertEqual(['片头', '正片', '片尾'], [s['shot_type'] for s in response.json()['storyboard']])
        self.assertEqual(4, llm.call_count)
        output = '\n'.join(logs.output)
        for marker in ['收到阶段二生成请求', '[Step 1/4]', '[Step 2/4]', '[Step 3/4]', '[Step 4/4]',
                       '将重新请求完整结果', '[旁白时长校验]', '[分镜配图]', '阶段二请求完成']:
            self.assertIn(marker, output)

    def test_existing_root_handler_cannot_suppress_console_and_file_progress(self):
        logger = logging.getLogger('backend')
        root = logging.getLogger()
        old_handlers, old_level, old_propagate = logger.handlers[:], logger.level, logger.propagate
        old_root_handlers, old_root_level = root.handlers[:], root.level
        logger.handlers.clear()
        root.handlers = [logging.NullHandler()]
        root.setLevel(logging.WARNING)
        stream = io.StringIO()
        token = REQUEST_ID.set('test-request')
        created = []
        try:
            with tempfile.TemporaryDirectory() as directory, contextlib.redirect_stdout(stream):
                path = Path(directory) / 'progress.log'
                configure_progress_logging(path)
                created = logger.handlers[:]
                configure_progress_logging(path)
                logging.getLogger('backend.agent').info('[Step 4/4] 分镜 JSON 重试中')
                self.assertEqual(2, len(logger.handlers))
                self.assertIn('[Step 4/4]', stream.getvalue())
                self.assertIn('任务=test-request', stream.getvalue())
                self.assertIn('分镜 JSON 重试中', path.read_text(encoding='utf-8'))
                for handler in created:
                    handler.close()
                created = []
        finally:
            for handler in created:
                handler.close()
            logger.handlers = old_handlers
            logger.setLevel(old_level)
            logger.propagate = old_propagate
            root.handlers, root.level = old_root_handlers, old_root_level
            REQUEST_ID.reset(token)

    def test_waiting_log_keeps_request_context_and_stops_after_operation(self):
        logger = Mock()
        seen = threading.Event()
        ids = []
        logger.info.side_effect = lambda *args: (ids.append(REQUEST_ID.get()), seen.set())
        token = REQUEST_ID.set('waiting-task')
        try:
            with waiting_progress(logger, '分镜智能体', interval=0.01):
                self.assertTrue(seen.wait(1))
            count = logger.info.call_count
            self.assertTrue(ids and all(value == 'waiting-task' for value in ids))
            self.assertEqual(count, logger.info.call_count)
        finally:
            REQUEST_ID.reset(token)

    def test_http_error_has_request_log_stage_and_task_id(self):
        with TestClient(main.app) as client, patch.object(main, 'generate_storyboard',
                side_effect=RuntimeError('分镜智能体连续 3 次未返回有效的完整 JSON')):
            with self.assertLogs('backend', level='INFO') as logs:
                response = client.post('/api/generate', json={'city': '杭州', 'theme': '自然风光',
                    'target_audience': '游客', 'video_style': '唯美抒情', 'duration': '30s'})
        self.assertEqual(500, response.status_code)
        self.assertIn('分镜智能体连续 3 次', response.json()['detail'])
        self.assertIn('收到阶段二生成请求', '\n'.join(logs.output))
        self.assertIn('阶段二生成失败', '\n'.join(logs.output))
        self.assertEqual('-', REQUEST_ID.get())


class DuplicateServiceTest(unittest.TestCase):
    def test_run_py_displays_requests_and_rejects_duplicate_startup(self):
        import os
        import subprocess
        import sys
        import time
        import urllib.error
        import urllib.request
        root = Path(__file__).resolve().parents[1]
        with tempfile.TemporaryDirectory() as directory, socket.socket() as probe:
            probe.bind(('127.0.0.1', 0))
            port = probe.getsockname()[1]
            probe.close()
            output_path = Path(directory) / 'console.log'
            environment = dict(os.environ, PYTHONUTF8='1', PYTHONUNBUFFERED='1',
                               STAGE2_PROGRESS_LOG=str(Path(directory) / 'progress.log'))
            command = [sys.executable, 'run.py', '--host', '127.0.0.1', '--port', str(port)]
            flags = subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0
            with output_path.open('w', encoding='utf-8') as output:
                process = subprocess.Popen(command, cwd=root, env=environment,
                                           stdout=output, stderr=subprocess.STDOUT, creationflags=flags)
                try:
                    base = f'http://127.0.0.1:{port}'
                    deadline = time.monotonic() + 15
                    while time.monotonic() < deadline:
                        try:
                            with urllib.request.urlopen(base + '/openapi.json', timeout=0.5):
                                break
                        except (OSError, urllib.error.URLError):
                            if process.poll() is not None:
                                self.fail(output_path.read_text(encoding='utf-8'))
                            time.sleep(0.1)
                    else:
                        self.fail('isolated stage2 startup timed out')
                    # 无效城市在调用 RAG/模型前返回 400，验证真实 HTTP 入口与日志，不产生外部调用。
                    request = urllib.request.Request(base + '/api/generate', method='POST',
                        headers={'Content-Type': 'application/json'}, data=json.dumps({
                            'city': '不支持的测试城市', 'theme': '自然风光', 'target_audience': '游客',
                            'video_style': '唯美抒情', 'duration': '15s'}).encode())
                    with self.assertRaises(urllib.error.HTTPError) as failure:
                        urllib.request.urlopen(request, timeout=3)
                    self.assertEqual(400, failure.exception.code)
                    duplicate = subprocess.run(command, cwd=root, env=environment, capture_output=True,
                                               timeout=10, creationflags=flags)
                    self.assertEqual(1, duplicate.returncode)
                    self.assertIn('不能重复启动', duplicate.stderr.decode('utf-8'))
                    console = output_path.read_text(encoding='utf-8')
                    self.assertIn('稳定运行', console)
                    self.assertIn('阶段二已就绪', console)
                    self.assertIn('收到阶段二生成请求', console)
                    self.assertIn('请求被拒绝', console)
                    self.assertIn('[任务=', console)
                    self.assertNotIn('Started reloader process', console)
                finally:
                    if process.poll() is None:
                        if os.name == 'nt':
                            subprocess.run(['taskkill', '/PID', str(process.pid), '/T', '/F'],
                                           capture_output=True, timeout=10, creationflags=flags)
                        else:
                            process.terminate()
                        process.wait(timeout=10)

    def test_existing_listener_is_rejected_without_starting_a_second_server(self):
        with tempfile.TemporaryDirectory() as directory, socket.socket() as listener:
            listener.bind(('127.0.0.1', 0))
            listener.listen()
            port = listener.getsockname()[1]
            with self.assertRaisesRegex(Stage2AlreadyRunning, '已被占用'):
                with stage2_service_guard('127.0.0.1', port, directory):
                    self.fail('duplicate startup must not enter the server')

    def test_guard_rejects_second_process_and_releases_on_exit(self):
        import subprocess
        import sys
        with tempfile.TemporaryDirectory() as directory, socket.socket() as probe:
            probe.bind(('127.0.0.1', 0))
            port = probe.getsockname()[1]
            probe.close()
            code = (
                'import sys\nfrom backend.service_guard import stage2_service_guard, Stage2AlreadyRunning\n'
                'try:\n with stage2_service_guard("127.0.0.1",int(sys.argv[1]),sys.argv[2]): pass\n'
                'except Stage2AlreadyRunning:\n sys.exit(7)\n')
            with stage2_service_guard('127.0.0.1', port, directory):
                child = subprocess.run([sys.executable, '-c', code, str(port), directory],
                                       capture_output=True, timeout=10)
                self.assertEqual(7, child.returncode, child.stderr.decode(errors='replace'))
            with stage2_service_guard('127.0.0.1', port, directory):
                pass


if __name__ == '__main__':
    unittest.main()
