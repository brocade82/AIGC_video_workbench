import unittest

from backend.title_card_prompts import (
    CARD_RULES, LEGACY_CARD_RULES, LEGACY_BACKGROUND_RULES, card_generation_prompt,
    card_visual_description, clean_card_description,
)


class TitleCardPromptsTest(unittest.TestCase):
    def test_actual_west_lake_card_keeps_scenery_and_typography(self):
        clean = clean_card_description(
            "cinematic ending title card, West Lake at dusk, warm sunset glow on water, "
            "silhouette and reflection of Leifeng Pagoda, elegant Chinese typography, slow pull back"
        )
        self.assertIn("West Lake at dusk", clean)
        self.assertIn("reflection of Leifeng Pagoda", clean)
        self.assertIn("slow pull back", clean)
        self.assertIn("ending title card", clean)
        self.assertIn("elegant Chinese typography", clean)

    def test_quoted_main_title_with_commas_stays_and_logo_footer_is_removed(self):
        clean = clean_card_description(
            "Wenzhou night view, Ou River lights, text overlay 'Wenzhou, waiting for you to dream', "
            "brand logo, footer fine print, ink wash style, fade out"
        )
        self.assertEqual("Wenzhou night view, Ou River lights, text overlay 'Wenzhou, waiting for you to dream', ink wash style, fade out", clean)

    def test_chinese_card_keeps_main_title_but_removes_small_print_and_codes(self):
        clean = clean_card_description(
            "雁荡山剪影，云海流动，主标题‘雁荡山·亿年狂野’再次出现，下方小字‘温州·雁荡山’，"
            "品牌标识码和防伪二维码，柔和光线，缓慢拉远"
        )
        self.assertEqual("雁荡山剪影, 云海流动, 主标题‘雁荡山·亿年狂野’再次出现, 柔和光线, 缓慢拉远", clean)

    def test_empty_or_old_background_prompt_becomes_a_title_card(self):
        prompt = card_generation_prompt("closing brand card, soft light, slow camera movement", '片尾', '西湖晨光')
        self.assertEqual(prompt, card_generation_prompt(prompt, '片尾', '西湖晨光'))
        self.assertNotIn("brand card", prompt)
        self.assertEqual(1, prompt.count(CARD_RULES))
        old = card_generation_prompt("West Lake at dawn. " + LEGACY_BACKGROUND_RULES, '片头', '西湖晨光')
        self.assertIn('opening title card', old)
        self.assertIn('西湖晨光', old)
        self.assertNotIn('No added text', old)

    def test_secondary_subtitle_is_removed_without_erasing_main_title(self):
        clean = clean_card_description("title '雁荡山·亿年狂野' and subtitle '温州·雁荡山', ink wash style")
        self.assertEqual("title '雁荡山·亿年狂野', ink wash style", clean)

    def test_upgrade_old_card_keeps_destination_and_replaces_stale_title(self):
        prompt = card_generation_prompt(
            "cinematic ending title card, Wuzhen canal at night, reflected lantern light, "
            "main title '旧片名', brand logo, footer fine print. " + LEGACY_CARD_RULES,
            '片尾', '乌镇，一梦江南',
        )
        self.assertIn('Wuzhen canal at night', prompt)
        self.assertIn('reflected lantern light', prompt)
        self.assertNotIn('旧片名', prompt)
        self.assertIn('乌镇，一梦江南', prompt)
        self.assertNotIn('brand logo', prompt)
        self.assertNotIn(LEGACY_CARD_RULES, prompt)
        self.assertIn('large expressive Chinese brush-calligraphy', prompt)
        self.assertIn('65-85%', prompt)
        self.assertIn('white, ivory or dark ink', prompt)
        self.assertEqual(prompt, card_generation_prompt(prompt, '片尾', '乌镇，一梦江南'))

    def test_long_title_keeps_full_text_and_large_multiline_layout(self):
        title = '乌镇AB面：一半烟火千年，一半灯火赛博'
        prompt = card_generation_prompt('Wuzhen canal, gentle push in', '片头', title)
        self.assertIn(title, prompt)
        self.assertIn('two balanced lines', prompt)
        self.assertIn('Render the main title only once', prompt)
        self.assertIn('no small regular-font central title', prompt.lower())
        self.assertIn('gentle push in', prompt)

    def test_workbench_visual_design_keeps_scenery_and_cleans_old_marks(self):
        visual = card_visual_description(
            '雁荡山云海，主标题‘旧片名’，防伪标志，印章，下方小字，缓慢拉远',
            '雁荡山·亿年狂野', '雁荡山',
        )
        self.assertIn('雁荡山云海', visual)
        self.assertIn('缓慢拉远', visual)
        self.assertIn('雁荡山·亿年狂野', visual)
        self.assertIn('大幅毛笔书法', visual)
        for unwanted in ('旧片名', '防伪标志', '印章', '下方小字'):
            self.assertNotIn(unwanted, visual)
        self.assertEqual(visual, card_visual_description(visual, '雁荡山·亿年狂野', '雁荡山'))

    def test_empty_visual_uses_current_destination_without_inventing_scenery(self):
        self.assertIn('乌镇的真实风景', card_visual_description('', '乌镇江南梦', '乌镇'))


if __name__ == "__main__":
    unittest.main()
