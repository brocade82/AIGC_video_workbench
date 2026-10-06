import json
import unittest
from unittest.mock import Mock
from backend.narration_budget import ensure_narration_fits, estimate_speech_seconds, required_speech_seconds, NarrationBudgetError


class NarrationBudgetTest(unittest.TestCase):
    def shot(self, narration='西湖晨光', english='West Lake dawn', **extra):
        return dict(narration=narration, subtitle_zh=narration, subtitle_en=english, **extra)

    def test_short_narration_does_not_add_model_calls(self):
        shots = [self.shot(shot_type='片头', copywriting='西湖晨光')]
        call = Mock()
        result = ensure_narration_fits(shots, [3], '唯美抒情', call)
        self.assertEqual(shots[0]['narration'], result[0]['narration'])
        call.assert_not_called()

    def test_shortens_spoken_title_and_keeps_full_display_title_and_other_fields(self):
        full = '西湖慢递：一封写给此刻的情书'
        original = self.shot(full, 'West Lake: A Letter Written to This Moment',
                             copywriting=full, shot_type='片头', prompt='cinematic title card', camera_movement='缓慢推进')
        call = Mock(return_value=json.dumps({'shots': [{
            'repair_id': 0, 'narration': '西湖慢递', 'subtitle_zh': '西湖慢递', 'subtitle_en': 'West Lake dream',
            'copywriting': '模型不应改标题', 'prompt': 'wrong', 'duration': '99s',
        }]}))
        result = ensure_narration_fits([original], [3], '唯美抒情', call)[0]
        self.assertEqual('西湖慢递', result['narration'])
        self.assertEqual(full, result['copywriting'])
        self.assertEqual('cinematic title card', result['prompt'])
        self.assertEqual('缓慢推进', result['camera_movement'])
        self.assertNotIn('duration', result)
        self.assertEqual(full, original['narration'])
        self.assertLessEqual(required_speech_seconds(result, '唯美抒情'), 2.55)
        call.assert_called_once()

    def test_checks_english_voice_budget_even_when_chinese_is_short(self):
        original = self.shot('西湖', 'A slow and beautiful journey around West Lake in the early morning light')
        call = Mock(return_value=json.dumps({'shots': [{
            'repair_id': 0, 'narration': '西湖', 'subtitle_zh': '西湖', 'subtitle_en': 'West Lake',
        }]}))
        result = ensure_narration_fits([original], [3], '', call, voice_language='en')
        self.assertEqual('West Lake', result[0]['subtitle_en'])
        call.assert_called_once()

    def test_repairs_only_overlong_shots_in_one_batch(self):
        long = '晨雾未散，橹声先入画。乌篷船过，一河江南。' * 3
        shots = [self.shot(long), self.shot(), self.shot(long)]
        call = Mock(return_value=json.dumps({'shots': [
            {'repair_id': i, 'narration': '橹声入画', 'subtitle_zh': '橹声入画', 'subtitle_en': 'Oars in mist'}
            for i in (0, 2)
        ]}))
        result = ensure_narration_fits(shots, [3, 3, 3], '', call)
        self.assertEqual(shots[1]['narration'], result[1]['narration'])
        self.assertEqual([0, 2], [item['repair_id'] for item in json.loads(call.call_args.args[1])['shots']])
        self.assertTrue(all(required_speech_seconds(s) <= 2.55 for s in result))
        call.assert_called_once()

    def test_unrepaired_overlong_text_stops_output_without_truncating(self):
        original = self.shot('晨雾轻笼乌镇，乌篷船穿过石桥，老街仍在梦里。' * 5)
        call = Mock(return_value='{"shots": []}')
        with self.assertRaisesRegex(NarrationBudgetError, '第 1 个分镜（中文）预计朗读') as failure:
            ensure_narration_fits([original], [3], '', call)
        self.assertEqual('NARRATION_TIMING_BUDGET', failure.exception.detail()['code'])
        self.assertEqual('too_long', failure.exception.issues[0]['reason'])
        self.assertEqual(2, call.call_count)
        self.assertTrue(original['narration'].endswith('老街仍在梦里。'))

    def test_short_normal_shot_is_kept_with_warning_without_model_calls(self):
        shot = self.shot('西湖', 'West Lake', shot_type='正片', copywriting='晨光映湖面', visual_description='晨光映在西湖湖面')
        call = Mock(return_value=json.dumps({'shots': [{
            'repair_id': 0, 'narration': '晨光映在西湖湖面，湖水轻轻荡开，清晨的风景缓缓入画。',
            'subtitle_zh': '晨光映在西湖湖面，湖水轻轻荡开，清晨的风景缓缓入画。',
            'subtitle_en': 'Morning light falls on West Lake as the water ripples and the quiet scene unfolds.',
        }]}))
        result = ensure_narration_fits([shot], [8], '', call, '西湖湖光山色')[0]
        self.assertEqual('晨光映湖面', result['copywriting'])
        self.assertEqual('西湖', result['narration'])
        self.assertIn('旁白较短', result['timing_warning'])
        call.assert_not_called()

    def test_chinese_voice_is_not_blocked_by_long_english_subtitles(self):
        shot = self.shot('西湖晨光', 'A slow and beautiful journey around West Lake in the early morning light', shot_type='正片')
        call = Mock()
        result = ensure_narration_fits([shot], [3], '', call)
        self.assertEqual(shot['subtitle_en'], result[0]['subtitle_en'])
        self.assertIn('另一语种字幕较长', result[0]['timing_warning'])
        call.assert_not_called()

    def test_english_voice_ignores_chinese_speech_budget_and_still_keeps_translation(self):
        shot = self.shot('晨光在西湖的湖面上展开一段悠然旅程。' * 3, 'West Lake dawn', shot_type='正片')
        call = Mock()
        result = ensure_narration_fits([shot], [3], '', call, voice_language='en')
        self.assertEqual(shot['narration'], result[0]['narration'])
        self.assertIn('另一语种字幕较长', result[0]['timing_warning'])
        call.assert_not_called()

    def test_time_is_borrowed_before_requesting_another_model_generation(self):
        shots = [self.shot('西湖晨光', shot_type='正片') for _ in range(5)]
        shots[1] = self.shot('清晨的湖光山色缓缓映入眼帘水面泛起涟漪', shot_type='正片')
        durations = [3] * 5
        call = Mock()
        result = ensure_narration_fits(shots, durations, '', call)
        self.assertEqual(15, sum(durations))
        self.assertGreater(durations[1], 3)
        self.assertTrue(all(d >= 2 for d in durations))
        self.assertEqual(shots[1]['narration'], result[1]['narration'])
        call.assert_not_called()

    def test_small_estimated_overrun_can_continue_for_actual_tts_check(self):
        shot = self.shot('清晨湖光山色缓缓映入眼帘', 'Morning light', shot_type='正片')
        call = Mock(return_value='{"shots": []}')
        result = ensure_narration_fits([shot], [3], '', call)
        self.assertEqual(shot['narration'], result[0]['narration'])
        self.assertIn('略超镜头预算', result[0]['timing_warning'])
        call.assert_not_called()

    def test_missing_selected_language_still_fails_with_specific_diagnostics(self):
        shot = self.shot('西湖晨光', '')
        with self.assertRaises(NarrationBudgetError) as failure:
            ensure_narration_fits([shot], [3], '', Mock(return_value='{"shots": []}'), voice_language='en')
        issue = failure.exception.issues[0]
        self.assertEqual('missing', issue['reason'])
        self.assertEqual('en', issue['language'])
        self.assertIn('缺少英文旁白', failure.exception.args[0])

    def test_invalid_duration_array_does_not_silently_skip_unchecked_shots(self):
        with self.assertRaises(ValueError):
            ensure_narration_fits([self.shot(), self.shot()], [3], '', Mock())

    def test_estimates_pauses_numbers_mixed_language_and_slow_style(self):
        self.assertEqual(0, estimate_speech_seconds(''))
        self.assertGreater(estimate_speech_seconds('2026年的西湖，AI之旅。'), estimate_speech_seconds('西湖之旅'))
        self.assertGreater(estimate_speech_seconds('西湖晨光', '唯美抒情'), estimate_speech_seconds('西湖晨光'))


if __name__ == '__main__':
    unittest.main()
