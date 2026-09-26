package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubtitleTimelineServiceTest {

    private final SubtitleTimelineService service = new SubtitleTimelineService();

    @Test
    void keepsLongChineseSubtitleOnOnePhysicalLine() {
        String text = "白天看山势壮阔，夜里看剪影变幻，出片率100%。"
                + "雁荡山，够奇、够险、够秀，够你刷屏。";

        List<SubtitleTimelineService.SubtitleCue> cues = service.planCues(text, 10.34);

        assertTrue(cues.size() >= 2);
        for (SubtitleTimelineService.SubtitleCue cue : cues) {
            assertFalse(cue.text().contains("\\N"));
            assertFalse(cue.text().contains("\n"));
        }
    }

    @Test
    void allocatesTheWholeSpokenDurationWithoutGaps() {
        List<SubtitleTimelineService.SubtitleCue> cues = service.planCues(
                "亿万年火山岩，切开镜头——奇峰怪石，连连闪现。", 5.62);

        assertFalse(cues.isEmpty());
        assertEquals(0.0, cues.get(0).startSeconds(), 0.0001);
        assertEquals(5.62, cues.get(cues.size() - 1).endSeconds(), 0.0001);
        for (int i = 1; i < cues.size(); i++) {
            assertEquals(cues.get(i - 1).endSeconds(), cues.get(i).startSeconds(), 0.0001);
        }
    }

    @Test
    void writesUtf8AssWithSafeAreaStyle() throws Exception {
        Path output = service.writeAss(
                Path.of("target", "subtitle-test", "scene.ass"),
                "飞瀑砸下水花，山涧自带BGM，冲！",
                5.02);

        String ass = Files.readString(output);
        assertTrue(ass.contains("PlayResX: 1280"));
        assertTrue(ass.contains("Microsoft YaHei,34"));
        assertTrue(ass.contains("Dialogue: 0,0:00:00.00,0:00:05.02"));
    }

    @Test
    void writesTwoRowsOnlyWhenSecondaryLanguageExists() throws Exception {
        Path output = service.writeAss(
                Path.of("target", "subtitle-test", "bilingual.ass"),
                "欢迎来到浙江",
                "Welcome to Zhejiang",
                3.0);

        String ass = Files.readString(output);
        assertTrue(ass.contains("Style: BilingualZh"));
        assertTrue(ass.contains("Style: BilingualEn"));
        assertTrue(ass.contains(",BilingualZh,,0,0,0,,{\\fs32}欢迎来到浙江"));
        assertTrue(ass.contains(",BilingualEn,,0,0,0,,{\\fs24}Welcome to Zhejiang"));
    }

    @Test
    void singleLineSubtitleDoesNotCreateASecondEmptyOrDuplicatedRow() throws Exception {
        Path output = service.writeAss(
                Path.of("target", "subtitle-test", "single-line.ass"),
                "欢迎来到浙江",
                3.0);

        String ass = Files.readString(output);
        assertFalse(ass.contains("Style: BilingualZh"));
        assertFalse(ass.contains("Style: BilingualEn"));
        assertEquals(1, ass.lines().filter(line -> line.startsWith("Dialogue: ")).count());
        assertEquals(1, ass.lines().filter(line -> line.contains("欢迎来到浙江")).count());
    }

    @Test
    void parsesExplicitBilingualDelimiterWithoutDuplicatingSingleLanguageText() {
        List<SubtitleTimelineService.SubtitleCue> bilingual = service.planCues(
                "江南水乡||Jiangnan Watertown", 2.0);

        assertEquals(1, bilingual.size());
        assertEquals("江南水乡", bilingual.get(0).text());
        assertEquals("Jiangnan Watertown", bilingual.get(0).secondaryText());

        List<SubtitleTimelineService.SubtitleCue> single = service.planCues("江南水乡", 2.0);
        assertEquals(1, single.size());
        assertTrue(single.get(0).secondaryText().isBlank());
    }

    @Test
    void keepsBothLanguagesVisibleWhenChunkCountsDiffer() {
        List<SubtitleTimelineService.SubtitleCue> cues = service.planBilingualCues(
                "雷峰塔夕照下，三潭印月",
                "Under the sunset of Leifeng Pagoda, the Three Pools Mirror the Moon.",
                3.0);

        assertTrue(cues.size() > 1);
        for (SubtitleTimelineService.SubtitleCue cue : cues) {
            assertFalse(cue.text().isBlank());
            assertFalse(cue.secondaryText().isBlank());
        }
        assertTrue(cues.stream().allMatch(cue -> cue.text().contains("雷峰塔夕照下")));
    }
}
