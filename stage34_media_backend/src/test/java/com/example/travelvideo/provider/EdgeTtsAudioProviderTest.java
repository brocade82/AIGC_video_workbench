package com.example.travelvideo.provider;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EdgeTtsAudioProviderTest {

    private final EdgeTtsAudioProvider provider = new EdgeTtsAudioProvider();

    @Test
    void explicitVoiceTakesPriorityOverEmotionAndRejectsWrongLanguage() {
        assertEquals("zh-CN-YunyangNeural", provider.voiceFor("欢快", "zh", "zh-CN-YunyangNeural"));
        assertEquals("zh-CN-XiaoxiaoNeural", provider.voiceFor("庄重", "zh", "zh-CN-XiaoxiaoNeural"));
        assertEquals("en-US-GuyNeural", provider.voiceFor("温暖", "en", "en-US-GuyNeural"));
        assertEquals("zh-CN-YunxiNeural", provider.voiceFor("庄重", "zh", "auto"));
        assertEquals("en-US-AriaNeural", provider.voiceFor("温暖", "en", null));
        assertThrows(IllegalArgumentException.class, () -> provider.voiceFor("温暖", "en", "zh-CN-XiaoxiaoNeural"));
        assertThrows(IllegalArgumentException.class, () -> provider.voiceFor("温暖", "zh", "unknown"));
    }

    @Test
    void englishUsesAnEnglishVoiceAndNaturalWordBasedTiming() {
        assertEquals("en-US-AriaNeural", provider.voiceFor("温暖", "en"));
        assertEquals("zh-CN-XiaoxiaoNeural", provider.voiceFor(null, "zh"));
        var style = provider.speechStyleFor("A quiet boat glides across the lake.", "温暖", 5.0, "en");
        assertEquals("+0%", style.rate());
    }

    @Test
    void usesTargetDurationAndExcitedEmotionToChooseRateAndPitch() {
        EdgeTtsAudioProvider.SpeechStyle style = provider.speechStyleFor(
                "灵峰、灵岩、大龙湫，三秒打卡雁荡山C位。", "激昂", 2.0);

        assertTrue(style.rate().startsWith("+"));
        assertEquals("+2Hz", style.pitch());
    }

    @Test
    void neverSlowsShortSpeechToFillTheScene() {
        EdgeTtsAudioProvider.SpeechStyle style = provider.speechStyleFor(
                "欢迎来到浙江", "庄重", 12.0);

        assertEquals("+0%", style.rate());
        assertEquals("-2Hz", style.pitch());
        assertEquals(List.of("--rate=+0%", "--pitch=-2Hz"), provider.tuningArguments(style));
    }
}
