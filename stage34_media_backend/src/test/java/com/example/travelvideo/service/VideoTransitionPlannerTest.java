package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VideoTransitionPlannerTest {

    private final VideoTransitionPlanner planner = new VideoTransitionPlanner();

    @Test
    void mapsKnownAndFallbackTransitions() {
        assertEquals(new VideoTransitionPlanner.TransitionSpec("fade", 0.04),
                planner.plan("切", 4, 4));
        assertEquals(0.44, planner.plan("叠化", 4, 4).durationSeconds(), 0.0001);
        assertEquals(0.36, planner.plan("", 4, 4).durationSeconds(), 0.0001);
    }

    @Test
    void limitsTransitionToTwentyPercentOfShorterScene() {
        VideoTransitionPlanner.TransitionSpec spec = planner.plan("淡入淡出", 1, 8);

        assertEquals("fade", spec.ffmpegType());
        assertEquals(0.20, spec.durationSeconds(), 0.0001);
    }

    @Test
    void calculatesTimelineAfterTransitionOverlaps() {
        double duration = planner.timelineDuration(
                List.of(4, 6, 6),
                List.of(
                        new VideoTransitionPlanner.TransitionSpec("dissolve", 0.35),
                        new VideoTransitionPlanner.TransitionSpec("fade", 0.45)
                ));

        assertEquals(15.20, duration, 0.0001);
    }

    @Test
    void alignsReportedEightSceneTimelineToWholeFrames() {
        List<Integer> durations = List.of(8, 8, 8, 8, 7, 7, 7, 7);
        List<String> kinds = List.of("dissolve", "cut", "cut", "cut", "cut", "dissolve", "cut");
        var transitions = java.util.stream.IntStream.range(0, kinds.size())
                .mapToObj(i -> planner.plan(kinds.get(i), durations.get(i), durations.get(i + 1)))
                .toList();

        assertEquals(58.92, planner.timelineDuration(durations, transitions), 0.0001);
        assertEquals(11, transitions.get(0).durationFrames());
        assertEquals(1, transitions.get(1).durationFrames());
    }

    @Test
    void rejectsInvalidSceneDurationsBeforeRendering() {
        assertThrows(IllegalArgumentException.class, () -> planner.plan("fade", Double.NaN, 8));
        assertThrows(IllegalArgumentException.class, () -> planner.plan("fade", 0.1, 8));
        assertThrows(IllegalArgumentException.class,
                () -> planner.timelineDuration(List.of(0, 8), List.of(planner.plan("cut", 8, 8))));
    }
}
