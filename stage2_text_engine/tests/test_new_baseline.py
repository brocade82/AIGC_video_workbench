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

    def generate(self, expected_context=None, card_artifacts=False, long_narration=False,
                 target_seconds=None, duration='30s', custom_materials=''):
        shots = [{'shot_id': i + 1, 'shot_type': role, 'duration': duration,
                  'scene_type': '远景', 'visual_description': '西湖湖面', 'copywriting': text,
                  'narration': text, 'subtitle_zh': text, 'subtitle_en': 'West Lake',
                  'bgm_style': '古筝', 'transition': '叠化', 'prompt': 'cinematic ink wash'}
                 for i, (role, duration, text) in enumerate([('片头', '3s', '西湖'), ('正片', '5s', '湖光山色'), ('片尾', '3s', '欢迎来杭州')])]
        shots[1]['narration'] = shots[1]['subtitle_zh'] = '清晨的湖光山色缓缓映入眼帘，水面轻轻荡开涟漪，远处山影与湖色相融，沿着湖岸走过，晨光里展开一段悠然旅程。'
        shots[1]['subtitle_en'] = ('Morning light opens a quiet view across West Lake, while gentle ripples move over the water. '
                                   'Distant hills meet the lake, and a peaceful walk along the shore begins a leisurely journey through the morning scenery.')
        if card_artifacts:
            for shot in (shots[0], shots[-1]):
                shot['visual_description'] = '西湖湖面，主标题“西湖”，品牌标识码，小字版权说明，柔和晨光'
                shot['prompt'] = "cinematic title card, West Lake, text overlay 'West Lake, welcome', brand logo, ink wash style"
        if long_narration:
            shots[0]['copywriting'] = shots[0]['narration'] = shots[0]['subtitle_zh'] = '西湖慢递：一封写给此刻的情书'
            shots[0]['subtitle_en'] = 'West Lake: A Letter Written to This Moment'
        replies = [json.dumps({'core_angle': '山水', 'key_elements': ['西湖']}),
                   json.dumps({'title': '西湖', 'copywriting': '西湖/shot/湖光山色/shot/欢迎来杭州'}),
                   json.dumps({'shots': shots})]
        if long_narration:
            replies.append(json.dumps({'shots': [{'repair_id': 0, 'narration': '西湖慢递', 'subtitle_zh': '西湖慢递', 'subtitle_en': 'West Lake dream'}]}))
        with patch.object(agent, 'get_rag_service', return_value=RagFixture()), patch.object(agent, '_call_llm', side_effect=replies) as llm:
            request = GenerateRequest(city='杭州', scenic_spot='西湖', theme='自然风光', target_audience='游客', video_style='唯美抒情', duration=duration,
                                      target_duration_seconds=target_seconds, custom_materials=custom_materials)
            result = agent.generate_storyboard(request)
            self.assertNotIn('{shot_count_range}', llm.call_args_list[2].args[0])
            self.assertIn('JSON 对象', llm.call_args_list[2].args[0])
            if expected_context:
                self.assertIn(expected_context, llm.call_args_list[1].args[1])
            if custom_materials:
                self.assertIn(custom_materials, llm.call_args_list[0].args[1])
                self.assertIn(custom_materials, llm.call_args_list[1].args[1])
                self.assertIn(custom_materials, llm.call_args_list[2].args[1])
                self.assertIn('核心创意', llm.call_args_list[0].args[0])
                self.assertIn('山水', llm.call_args_list[2].args[1])
            return result

    def test_planning_result_and_original_requirements_reach_storyboard(self):
        result = self.generate(custom_materials='人物穿红衣，黄昏逆光，镜头缓慢推进')
        self.assertEqual('山水', result.content_plan['core_angle'])
        self.assertEqual(['西湖'], result.content_plan['key_elements'])

    def test_saved_plan_copywriting_mode_skips_storyboard_and_keeps_custom_direction(self):
        plan = {'core_angle': '家庭黄昏慢游', 'key_elements': ['逆光', '湖畔']}
        request = GenerateRequest(city='杭州', theme='综合', target_audience='家庭', video_style='唯美抒情', duration='30s',
                                  generation_mode='copywriting', content_plan_override=plan)
        with patch.object(agent, 'get_rag_service', return_value=RagFixture()), patch.object(agent, '_call_llm',
                return_value=json.dumps({'title':'黄昏湖畔','copywriting':'为家人保留一段慢时光。'})) as llm:
            result = agent.generate_storyboard(request)
        self.assertEqual(1, llm.call_count)
        self.assertIn('家庭黄昏慢游', llm.call_args.args[1])
        self.assertEqual(plan, result.content_plan)
        self.assertEqual('copywriting', result.generation_mode)
        self.assertEqual([], result.storyboard)
        with patch.object(main, 'generate_storyboard', return_value=result), patch.object(main, 'get_image_candidates') as images:
            response = self.client.post('/api/generate', json=request.model_dump())
        self.assertEqual(200, response.status_code)
        self.assertEqual('copywriting', response.json()['generation_mode'])
        images.assert_not_called()

    def test_saved_plan_and_copywriting_are_used_without_rewriting_either(self):
        plan = {'core_angle': '用户保存的创意', 'key_elements': ['湖畔']}
        text = '用户保存的完整文案/shot/欢迎来西湖'
        request = GenerateRequest(city='杭州', theme='综合', target_audience='游客', video_style='唯美抒情', duration='15s',
                                  generation_mode='storyboard', content_plan_override=plan, copywriting_override=text, title_override='用户片名')
        shots = [{'shot_id': i+1, 'duration':'3s', 'scene_type':'远景', 'visual_description':'湖畔', 'narration':phrase,
                  'copywriting':phrase, 'subtitle_zh':phrase, 'subtitle_en':'West Lake', 'bgm_style':'古筝'} for i, phrase in enumerate(['西湖','欢迎'])]
        with patch.object(agent, 'get_rag_service', return_value=RagFixture()), patch.object(agent, '_call_llm', return_value=json.dumps({'shots':shots})) as llm:
            result = agent.generate_storyboard(request)
        self.assertEqual(1, llm.call_count)
        self.assertIn(text, llm.call_args.args[1]); self.assertIn('用户保存的创意', llm.call_args.args[1])
        self.assertEqual(text, result.copywriting); self.assertEqual('用户片名', result.title)
        self.assertEqual('storyboard', result.generation_mode); self.assertEqual(plan, result.content_plan)
        self.assertEqual(15, sum(shot.duration_seconds for shot in result.storyboard))
        with patch.object(agent, '_call_llm') as unused:
            with self.assertRaises(ValueError):
                agent.generate_storyboard(request.model_copy(update={'copywriting_override':''}))
            unused.assert_not_called()

    def test_preserves_new_roles_prompts_timecodes_and_bilingual_workbench_contract(self):
        result = self.generate()
        self.assertEqual('2.1', result.schema_version)
        self.assertEqual(30, sum(s.duration_seconds for s in result.storyboard))
        self.assertEqual(['片头', '正片', '片尾'], [s.shot_type for s in result.storyboard])
        self.assertEqual(['3s', '24s', '3s'], [s.duration for s in result.storyboard])
        self.assertEqual('00:30', result.storyboard[-1].end_time)
        self.assertTrue(all(s.prompt and s.subtitle_zh and s.subtitle_en for s in result.storyboard))
        self.assertEqual('西湖', result.storyboard[0].copywriting)

    def test_actual_workbench_target_overrides_legacy_duration_bucket(self):
        result = self.generate(target_seconds=45, duration='60s')
        self.assertEqual('45s', result.total_duration)
        self.assertEqual(45, result.total_duration_seconds)
        self.assertEqual(45, sum(s.duration_seconds for s in result.storyboard))
        self.assertEqual('00:45', result.storyboard[-1].end_time)

    def test_budget_failure_has_structured_http_422_without_starting_media(self):
        from backend.narration_budget import NarrationBudgetError
        issue = {'sceneNo': 2, 'language': 'en', 'reason': 'too_long', 'estimatedSpeechSeconds': 8,
                 'availableSeconds': 2.5, 'plannedSeconds': 3, 'message': '第 2 个分镜（英文）预计朗读 8 秒，可用 2.5 秒'}
        with patch.object(main, 'generate_storyboard', side_effect=NarrationBudgetError([issue])):
            response = self.client.post('/api/generate', json={'city': '杭州', 'theme': '综合',
                'target_audience': '游客', 'video_style': '科技感', 'duration': '15s', 'voice_language': 'en'})
        self.assertEqual(422, response.status_code)
        self.assertEqual('NARRATION_TIMING_BUDGET', response.json()['detail']['code'])
        self.assertEqual(issue, response.json()['detail']['issues'][0])

    def test_card_prompts_keep_main_title_without_footer_or_brand_requests(self):
        result = self.generate(card_artifacts=True)
        for shot in (result.storyboard[0], result.storyboard[-1]):
            self.assertIn('西湖湖面', shot.visual_description)
            self.assertIn('柔和晨光', shot.visual_description)
            self.assertIn(shot.copywriting, shot.visual_description)
            self.assertIn('大幅毛笔书法', shot.visual_description)
            self.assertNotIn('品牌标识码', shot.visual_description)
            self.assertNotIn('小字版权说明', shot.visual_description)
            self.assertIn('title card', shot.prompt)
            self.assertIn('large expressive Chinese brush-calligraphy', shot.prompt)
            self.assertIn(shot.copywriting, shot.prompt)
            self.assertNotIn('brand logo', shot.prompt)
            self.assertNotIn('No added text', shot.prompt)
            self.assertIn('No footer fine print', shot.prompt)
            self.assertTrue(shot.copywriting and shot.narration and shot.subtitle_zh and shot.subtitle_en)
        self.assertEqual('西湖', result.storyboard[0].copywriting)
        self.assertEqual('欢迎来杭州', result.storyboard[-1].copywriting)
        self.assertEqual('西湖湖面', result.storyboard[1].visual_description)
        self.assertEqual('cinematic ink wash', result.storyboard[1].prompt)

    def test_narration_repair_preserves_title_card_and_exact_total_duration(self):
        result = self.generate(long_narration=True)
        opening = result.storyboard[0]
        self.assertEqual('西湖慢递：一封写给此刻的情书', opening.copywriting)
        self.assertEqual('西湖慢递', opening.narration)
        self.assertEqual('西湖慢递||West Lake dream', opening.subtitle)
        self.assertIn(opening.copywriting, opening.prompt)
        self.assertEqual(30, sum(s.duration_seconds for s in result.storyboard))
        self.assertEqual('00:30', result.storyboard[-1].end_time)

    def test_duration_distribution_uses_spoken_length_and_keeps_short_cards(self):
        shots = [{'duration': '3s', 'narration': '西湖'}, {'duration': '3s', 'narration': '湖光山色'},
                 {'duration': '3s', 'narration': '白墙黛瓦，小桥流水，晨雾中一只乌篷船缓缓穿过石桥。'},
                 {'duration': '3s', 'narration': '欢迎来杭州'}]
        allocated = agent._allocate_durations(shots, 30, '唯美抒情')
        self.assertEqual(30, sum(allocated))
        self.assertGreater(allocated[2], allocated[1])
        self.assertTrue(2 <= allocated[0] <= 4 and 2 <= allocated[-1] <= 4)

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
