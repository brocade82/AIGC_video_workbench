package com.example.travelvideo.provider;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EdgeTtsAudioProviderTest {

    private final EdgeTtsAudioProvider provider = new EdgeTtsAudioProvider();

    @Test
    void usesTargetDurationAndExcitedEmotionToChooseRateAndPitch() {
        EdgeTtsAudioProvider.SpeechStyle style = provider.speechStyleFor(
                "灵峰、灵岩、大龙湫，三秒打卡雁荡山C位。", "激昂", 2.0);

        assertTrue(style.rate().startsWith("+"));
        assertEquals("+2Hz", style.pitch());
    }

    @Test
    void clampsSlowSpeechAndLowersPitchForSeriousNarration() {
        EdgeTtsAudioProvider.SpeechStyle style = provider.speechStyleFor(
                "欢迎来到浙江", "庄重", 12.0);

        assertEquals("-12%", style.rate());
        assertEquals("-2Hz", style.pitch());
        assertEquals(List.of("--rate=-12%", "--pitch=-2Hz"), provider.tuningArguments(style));
    }
}
