import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from PIL import Image
from fastapi.testclient import TestClient
from backend import agent, main, user_materials
from backend.storyboard_schema import GenerateRequest


class RagFixture:
    def search_for_generation(self, **kwargs):
        return '西湖景观事实资料'

    def search(self, **kwargs):
        return [{'material_name': '西湖', 'scene_type': '景区推荐', 'content': '湖光山色', 'score': 0.9}]


class NewBaselineTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        for name, value in [('USER_UPLOAD_DIR', self.root), ('USER_IMG_DIR', self.root / 'images'), ('USER_TEXT_DIR', self.root / 'texts'), ('ASSETS_DIR', self.root.parent)]:
            p = patch.object(user_materials, name, str(value)); p.start(); self.addCleanup(p.stop)
        mount = next(route.app for route in main.app.routes if getattr(route, 'path', '') == '/user_uploads')
        for name, value in [('directory', str(self.root)), ('all_directories', [str(self.root)]), ('config_checked', False)]:
            p = patch.object(mount, name, value); p.start(); self.addCleanup(p.stop)
        self.client = TestClient(main.app)

    def image_bytes(self):
        stream = io.BytesIO()
        Image.new('RGB', (40, 30), 'green').save(stream, 'PNG')
        return stream.getvalue()

    def generate(self, expected_context=None):
        shots = [{'shot_id': i + 1, 'shot_type': role, 'duration': duration,
                  'scene_type': '远景', 'visual_description': '西湖湖面', 'copywriting': text,
                  'narration': text, 'subtitle_zh': text, 'subtitle_en': 'West Lake',
                  'bgm_style': '古筝', 'transition': '叠化', 'prompt': 'cinematic ink wash'}
                 for i, (role, duration, text) in enumerate([('片头', '3s', '西湖'), ('正片', '5s', '湖光山色'), ('片尾', '3s', '欢迎来杭州')])]
        replies = [json.dumps({'core_angle': '山水', 'key_elements': ['西湖']}),
                   json.dumps({'title': '西湖', 'copywriting': '西湖/shot/湖光山色/shot/欢迎来杭州'}),
                   json.dumps({'shots': shots})]
        with patch.object(agent, 'get_rag_service', return_value=RagFixture()), patch.object(agent, '_call_llm', side_effect=replies) as llm:
            request = GenerateRequest(city='杭州', scenic_spot='西湖', theme='自然风光', target_audience='游客', video_style='唯美抒情', duration='30s')
            result = agent.generate_storyboard(request)
            self.assertNotIn('{shot_count_range}', llm.call_args_list[2].args[0])
            self.assertIn('JSON 对象', llm.call_args_list[2].args[0])
            if expected_context:
                self.assertIn(expected_context, llm.call_args_list[1].args[1])
            return result

    def test_preserves_new_roles_prompts_timecodes_and_bilingual_workbench_contract(self):
        result = self.generate()
        self.assertEqual('2.1', result.schema_version)
        self.assertEqual(30, sum(s.duration_seconds for s in result.storyboard))
        self.assertEqual(['片头', '正片', '片尾'], [s.shot_type for s in result.storyboard])
        self.assertEqual(['3s', '24s', '3s'], [s.duration for s in result.storyboard])
        self.assertEqual('00:30', result.storyboard[-1].end_time)
        self.assertTrue(all(s.prompt and s.subtitle_zh and s.subtitle_en for s in result.storyboard))
        self.assertEqual('西湖', result.storyboard[0].copywriting)

    def test_upload_persists_preview_and_survives_missing_pexels_index(self):
        response = self.client.post('/api/upload-materials', files=[('files', ('lake.png', self.image_bytes(), 'image/png')), ('files', ('facts.txt', '只使用我提供的资料'.encode(), 'text/plain'))])
        self.assertEqual(200, response.status_code, response.text)
        records = self.client.get('/api/materials').json()['data']
        self.assertEqual(2, len(records))
        self.assertIn('只使用我提供的资料', user_materials.get_text_context())
        candidate = user_materials.get_image_candidates()[0]
        self.assertTrue(Path(candidate['abs_path']).is_file())
        self.assertEqual(200, self.client.get(candidate['image_url']).status_code)
        result = self.generate()
        with patch.object(main, 'generate_storyboard', return_value=result), patch('backend.pexels_search.get_image_search', side_effect=FileNotFoundError('offline index')):
            generated = self.client.post('/api/generate', json={'city': '杭州', 'theme': '自然风光', 'target_audience': '游客', 'video_style': '唯美抒情', 'duration': '30s'})
        self.assertEqual(200, generated.status_code, generated.text)
        self.assertTrue(all(s['candidate_images'][0]['source'] == 'user' for s in generated.json()['storyboard']))
        self.assertEqual(200, self.client.delete('/api/materials/image/lake.png').status_code)
        self.assertEqual([], user_materials.get_image_candidates())

    def test_bad_batch_does_not_write_any_files(self):
        response = self.client.post('/api/upload-materials', files=[('files', ('facts.txt', b'valid text', 'text/plain')), ('files', ('fake.png', b'not an image', 'image/png'))])
        self.assertEqual(400, response.status_code)
        self.assertEqual([], user_materials.list_materials())

    def test_duplicate_filenames_keep_both_materials(self):
        for _ in range(2):
            self.assertEqual(200, self.client.post('/api/upload-materials', files={'files': ('facts.txt', b'text', 'text/plain')}).status_code)
        self.assertEqual(2, len(user_materials.list_materials()))

    def test_user_text_is_used_for_video_and_heritage_options_remain(self):
        self.client.post('/api/upload-materials', files={'files': ('brand.txt', '品牌资料'.encode(), 'text/plain')})
        self.generate(expected_context='品牌资料')
        self.assertIn('非遗文化', self.client.get('/api/options').json()['data']['themes'])

    def test_duration_weights_reject_nan_and_excessive_shot_counts(self):
        allocated = agent._allocate_durations([{'duration': 'nan'}, {'duration': '-3s'}, {'duration': 'inf'}], 15)
        self.assertEqual(15, sum(allocated))
        self.assertTrue(all(d >= 2 for d in allocated))
        with self.assertRaises(RuntimeError):
            agent._allocate_durations([{'duration': '3s'}] * 9, 15)


if __name__ == '__main__':
    unittest.main()
