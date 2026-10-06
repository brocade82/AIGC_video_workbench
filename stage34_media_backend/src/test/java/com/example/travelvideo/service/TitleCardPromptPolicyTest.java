package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TitleCardPromptPolicyTest {
    @Test void keepsLandscapeAndCameraFromActualWestLakePrompt() {
        String clean = TitleCardPromptPolicy.cleanCardDescription("cinematic ending title card, West Lake at dusk, "
                + "warm sunset glow on water, silhouette and reflection of Leifeng Pagoda, elegant Chinese typography, slow pull back");
        assertTrue(clean.contains("West Lake at dusk"));
        assertTrue(clean.contains("reflection of Leifeng Pagoda"));
        assertTrue(clean.contains("slow pull back"));
        assertTrue(clean.contains("ending title card")); assertTrue(clean.contains("elegant Chinese typography"));
    }

    @Test void keepsQuotedMainTitleWithCommasAndRemovesInventedLogoFooter() {
        assertEquals("Wenzhou night view, Ou River lights, text overlay 'Wenzhou, waiting for you to dream', ink wash style, fade out",
                TitleCardPromptPolicy.cleanCardDescription("Wenzhou night view, Ou River lights, "
                        + "text overlay 'Wenzhou, waiting for you to dream', brand logo, footer fine print, ink wash style, fade out"));
    }

    @Test void removesChineseBrandAndAntiforgeryInstructionsFromExistingScenes() {
        assertEquals("雁荡山剪影, 云海流动, 主标题‘雁荡山·亿年狂野’再次出现, 柔和光线, 缓慢拉远",
                TitleCardPromptPolicy.cleanCardDescription("雁荡山剪影，云海流动，主标题‘雁荡山·亿年狂野’再次出现，"
                        + "下方小字‘温州·雁荡山’，品牌标识码和防伪二维码，柔和光线，缓慢拉远"));
    }

    @Test void handlesStageTwoRulesWithoutDuplicatingOrLosingScenery() {
        String prompt = TitleCardPromptPolicy.generationPrompt("West Lake at dawn, no text", "片头", "西湖晨光");
        assertTrue(prompt.contains("opening title card")); assertTrue(prompt.contains("西湖晨光"));
        assertFalse(prompt.contains("no text"));
        assertEquals(prompt, TitleCardPromptPolicy.generationPrompt(prompt, "片头", "西湖晨光"));
        assertEquals("", TitleCardPromptPolicy.cleanCardDescription(null));
        assertTrue(TitleCardPromptPolicy.isTitleCard("片尾"));
        assertFalse(TitleCardPromptPolicy.isTitleCard("正片"));
    }

    @Test void preservesMainTitleWhenSubtitleSharesTheClause() {
        assertEquals("title '雁荡山·亿年狂野', ink wash style",
                TitleCardPromptPolicy.cleanCardDescription("title '雁荡山·亿年狂野' and subtitle '温州·雁荡山', ink wash style"));
    }

    @Test void restoresLargeBrushTitleForOldWuzhenCardAndAlignsQuotedText() {
        String prompt = TitleCardPromptPolicy.generationPrompt(
                "cinematic ending title card, Wuzhen canal at night, reflected lantern light, "
                + "main title '旧片名', brand logo, footer fine print. "
                + "Use a designed cinematic title card with one prominent main title at the center. "
                + "Keep the lower edge clean. No footer fine print, decorative subtitles, extra English lines, "
                + "logos, brand marks, seals, QR codes, anti-counterfeit codes, copyright credits or watermarks.",
                "片尾", "乌镇，一梦江南");
        assertTrue(prompt.contains("Wuzhen canal at night"));
        assertTrue(prompt.contains("reflected lantern light"));
        assertTrue(prompt.contains("乌镇，一梦江南"));
        assertFalse(prompt.contains("旧片名")); assertFalse(prompt.contains("brand logo"));
        assertFalse(prompt.contains("one prominent main title at the center"));
        assertTrue(prompt.contains("large expressive Chinese brush-calligraphy"));
        assertTrue(prompt.contains("65-85%")); assertTrue(prompt.contains("white, ivory or dark ink"));
        assertEquals(prompt, TitleCardPromptPolicy.generationPrompt(prompt, "片尾", "乌镇，一梦江南"));
    }

    @Test void keepsFullLongTitleInOneLargeMultilineBlock() {
        String title = "乌镇AB面：一半烟火千年，一半灯火赛博";
        String prompt = TitleCardPromptPolicy.generationPrompt("Wuzhen canal, gentle push in", "片头", title);
        assertTrue(prompt.contains(title)); assertTrue(prompt.contains("two balanced lines"));
        assertTrue(prompt.contains("Render the main title only once"));
        assertTrue(prompt.contains("No small regular-font central title"));
        assertTrue(prompt.contains("gentle push in"));
    }
}
