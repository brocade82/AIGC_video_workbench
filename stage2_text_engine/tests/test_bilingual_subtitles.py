import unittest
from unittest.mock import patch

from backend.agent import _ensure_bilingual_subtitles


class BilingualSubtitleGuardTest(unittest.TestCase):

    @patch("backend.agent._call_llm")
    def test_complete_bilingual_shots_do_not_call_repair(self, call_llm):
        shots = [{
            "narration": "晨雾轻笼西湖。",
            "subtitle_zh": "晨雾轻笼西湖。",
            "subtitle_en": "Morning mist veils West Lake.",
        }]

        result = _ensure_bilingual_subtitles(shots)

        self.assertEqual("晨雾轻笼西湖。", result[0]["subtitle_zh"])
        self.assertEqual("Morning mist veils West Lake.", result[0]["subtitle_en"])
        call_llm.assert_not_called()

    @patch("backend.agent._call_llm")
    def test_missing_english_is_repaired_in_one_batch(self, call_llm):
        call_llm.return_value = """{
          "shots": [
            {
              "repair_id": 0,
              "subtitle_zh": "晨雾轻笼西湖。",
              "subtitle_en": "Morning mist veils West Lake."
            },
            {
              "repair_id": 1,
              "subtitle_zh": "三潭印月。",
              "subtitle_en": "The Three Pools Mirror the Moon."
            }
          ]
        }"""
        shots = [
            {"narration": "晨雾轻笼西湖。", "subtitle_zh": "晨雾轻笼西湖。", "subtitle_en": ""},
            {"narration": "三潭印月。", "subtitle_zh": "三潭印月。", "subtitle_en": None},
        ]

        result = _ensure_bilingual_subtitles(shots)

        self.assertTrue(all(shot["subtitle_zh"] and shot["subtitle_en"] for shot in result))
        call_llm.assert_called_once()

    @patch("backend.agent._call_llm", return_value='{"shots": []}')
    def test_incomplete_repair_stops_single_language_output(self, _call_llm):
        shots = [{
            "narration": "晨雾轻笼西湖。",
            "subtitle_zh": "晨雾轻笼西湖。",
            "subtitle_en": "",
        }]

        with self.assertRaisesRegex(RuntimeError, "已停止生成以避免单语成片"):
            _ensure_bilingual_subtitles(shots)


if __name__ == "__main__":
    unittest.main()
