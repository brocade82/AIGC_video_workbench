package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TargetVideoDurationTest {
    private final NarrationTimingService timing = new NarrationTimingService(new FfmpegProcessRunner());
    private final VideoTransitionPlanner transitions = new VideoTransitionPlanner();

    @Test
    void reportedFiveScenesKeepFifteenSecondsWithShortSpeechAndOverlappingTransitions() {
        var scenes = scenes(5, 3);
        var inspected = plans(scenes, List.of(1.262, 2.2, 2.317, 2.274, 2.196));
        var fitted = timing.fitTimeline(scenes, inspected, 15, transitions);
        assertTimeline(15, scenes, fitted);
        assertEquals(3, fitted.get(0).renderDurationSeconds());
        assertEquals(3, fitted.get(fitted.size() - 1).renderDurationSeconds());
        assertTrue(fitted.stream().mapToDouble(NarrationTimingService.SceneTiming::renderDurationSeconds).sum() > 15);
        assertTrue(scenes.stream().allMatch(s -> s.getDuration() == 3));
    }

    @Test
    void fullSpeechReceivesTimeFromOtherScenesAndIsNeverCut() {
        var scenes = scenes(5, 3);
        var inspected = plans(scenes, List.of(1.0, 7.0, 1.0, 1.0, 1.0));
        var fitted = timing.fitTimeline(scenes, inspected, 15, transitions);
        assertTimeline(15, scenes, fitted);
        assertTrue(fitted.get(1).renderDurationSeconds() > 5);
        assertTrue(fitted.get(1).voiceTempo() <= 1.35);
    }

    @Test
    void impossibleSpeechBudgetFailsInsteadOfPublishingLongerVideoOrCutSpeech() {
        var scenes = scenes(5, 3);
        var inspected = plans(scenes, List.of(1.0, 30.0, 1.0, 1.0, 1.0));
        var failure = assertThrows(IllegalArgumentException.class,
                () -> timing.fitTimeline(scenes, inspected, 15, transitions));
        assertTrue(failure.getMessage().contains("精简阶段二台词"));
    }

    @Test
    void everyRequestedDurationAndMixedTransitionsRemainExactToTheFrame() {
        for (int target = 15; target <= 180; target += 15) {
            for (String transition : List.of("切", "叠化", "左滑", "淡出")) {
                var scenes = scenes(5, 3);
                scenes.forEach(s -> s.setTransition(transition));
                var fitted = timing.fitTimeline(scenes, plans(scenes, List.of(1.0, 1.5, 2.0, 1.5, 1.0)), target, transitions);
                assertTimeline(target, scenes, fitted);
            }
        }
    }

    private List<Storyboard> scenes(int count, int seconds) {
        var scenes = new ArrayList<Storyboard>();
        for (int i = 0; i < count; i++) {
            var scene = new Storyboard(); scene.setSceneNo(i + 1); scene.setDuration(seconds);
            scene.setShotType(i == 0 ? "片头" : i == count - 1 ? "片尾" : "正片");
            scene.setTransition(i % 2 == 0 ? "淡入" : "切"); scenes.add(scene);
        }
        return scenes;
    }

    private List<NarrationTimingService.SceneTiming> plans(List<Storyboard> scenes, List<Double> speech) {
        var result = new ArrayList<NarrationTimingService.SceneTiming>();
        for (int i = 0; i < scenes.size(); i++) {
            result.add(timing.plan(scenes.get(i), new NarrationTimingService.VoiceTiming(speech.get(i) + .5, speech.get(i), true)));
        }
        return result;
    }

    private void assertTimeline(double target, List<Storyboard> scenes, List<NarrationTimingService.SceneTiming> plans) {
        var durations = plans.stream().map(NarrationTimingService.SceneTiming::renderDurationSeconds).toList();
        var fades = new ArrayList<VideoTransitionPlanner.TransitionSpec>();
        for (int i = 1; i < scenes.size(); i++) fades.add(transitions.plan(scenes.get(i - 1).getTransition(), durations.get(i - 1), durations.get(i)));
        assertEquals(target, transitions.timelineDuration(durations, fades), .000001);
        for (int i = 0; i < scenes.size(); i++) {
            var plan = plans.get(i);
            double pause = "正片".equals(scenes.get(i).getShotType()) ? .5 : 1;
            assertTrue(plan.renderDurationSeconds() + 1e-6 >= plan.audioTrimEndSeconds() / plan.voiceTempo() + pause);
            assertTrue(plan.voiceTempo() >= 1 && plan.voiceTempo() <= 1.35);
        }
    }
}
