package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class NarrationTimingServiceTest {
    private final NarrationTimingService timing = new NarrationTimingService(new FfmpegProcessRunner());

    @Test
    void shortensLongTailWithoutChangingAuthoredPlanOrSlowingVoice() {
        Storyboard scene = scene(6, "正片");
        scene.setStartTime("00:10"); scene.setEndTime("00:16");
        var plan = timing.plan(scene, new NarrationTimingService.VoiceTiming(2.86, 2.274, true));
        assertEquals(2.92, plan.renderDurationSeconds(), 0.00001);
        assertEquals(1, plan.voiceTempo());
        assertEquals(2.274, plan.subtitleDurationSeconds());
        assertTrue(plan.renderDurationSeconds() - plan.subtitleDurationSeconds() <= 0.8);
        timing.apply(scene, plan);
        assertEquals(6, scene.getDuration());
        assertEquals("00:10", scene.getStartTime()); assertEquals("00:16", scene.getEndTime());
        assertEquals(2.92, scene.getRenderedDurationSeconds());
        assertEquals("SHORTENED", scene.getTimingAdjustment());
        assertNotNull(scene.getTimingWarning());
    }

    @Test
    void longSpeechIsCompleteWithinTempoLimitAndHasTransitionRoom() {
        var plan = timing.plan(scene(3, "正片"), new NarrationTimingService.VoiceTiming(9.6, 9, true));
        assertEquals(1.35, plan.voiceTempo());
        assertTrue(plan.renderDurationSeconds() >= plan.audioTrimEndSeconds() / plan.voiceTempo() + 0.5);
        assertTrue(plan.renderDurationSeconds() > 3);
        assertEquals("EXTENDED", plan.adjustment());
    }

    @Test
    void titleCardsHaveLongerHoldAndMinimumSceneProtectsShortUtterances() {
        var voice = new NarrationTimingService.VoiceTiming(2.86, 2.274, true);
        var card = timing.plan(scene(6, "片尾"), voice);
        var body = timing.plan(scene(6, "正片"), voice);
        assertEquals(0.48, card.renderDurationSeconds() - body.renderDurationSeconds(), 0.00001);
        var shortVoice = timing.plan(scene(6, null), new NarrationTimingService.VoiceTiming(0.8, 0.7, true));
        assertEquals(2, shortVoice.renderDurationSeconds());
    }

    @Test
    void plannedModeKeepsDurationForStageTwoCoordination() {
        ReflectionTestUtils.setField(timing, "mode", "planned");
        var plan = timing.plan(scene(9, "正片"), new NarrationTimingService.VoiceTiming(3.43, 2.856, true));
        assertEquals(9, plan.renderDurationSeconds());
        assertEquals(1, plan.voiceTempo());
        assertEquals("PLANNED", plan.adjustment());
    }

    @Test
    void internalAndLeadingPausesArePreservedAndOnlyTailIsDetected() throws Exception {
        String output = "silence_start: 0\nsilence_end: 0.4\nsilence_start: 2\nsilence_end: 3\n"
                + "silence_start: 4.2\nsilence_end: 6.0";
        assertEquals(4.2, NarrationTimingService.parseInspection(output, 6).speechEndSeconds());
        assertEquals(6, NarrationTimingService.parseInspection(
                "silence_start: 2\nsilence_end: 3", 6).speechEndSeconds());
        assertEquals(6, NarrationTimingService.parseInspection("", 6).speechEndSeconds());
    }

    @Test
    void rejectsEntirelySilentAudio() {
        assertThrows(IOException.class, () -> NarrationTimingService.parseInspection(
                "silence_start: 0\nsilence_end: 6", 6));
    }

    @Test
    void detectionFailureRetainsCompleteVoiceAndDoesNotShorten() throws Exception {
        var runner = mock(FfmpegProcessRunner.class);
        when(runner.run(any(), any(), anyString())).thenThrow(new IOException("decode failure"));
        var service = new NarrationTimingService(runner);
        var voice = service.inspect("ffmpeg", Path.of("voice.mp3"), 2.86);
        var plan = service.plan(scene(6, "正片"), voice);
        assertFalse(voice.verified());
        assertEquals(6, plan.renderDurationSeconds());
        assertEquals(2.86, plan.audioTrimEndSeconds());
        assertNotNull(plan.warning());
    }

    @Test
    void invalidSettingsAreRejectedBeforeAudioIsCut() {
        ReflectionTestUtils.setField(timing, "bodyTailSeconds", 0.1);
        assertThrows(IllegalArgumentException.class, () -> timing.plan(scene(6, "正片"),
                new NarrationTimingService.VoiceTiming(3, 2.5, true)));
    }

    private Storyboard scene(int duration, String role) {
        Storyboard scene = new Storyboard(); scene.setDuration(duration); scene.setShotType(role);
        return scene;
    }
}
