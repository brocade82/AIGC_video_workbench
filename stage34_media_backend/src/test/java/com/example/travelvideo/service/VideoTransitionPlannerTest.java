package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VideoTransitionPlannerTest {

    private final VideoTransitionPlanner planner = new VideoTransitionPlanner();

    @Test
    void mapsKnownAndFallbackTransitions() {
        assertEquals(new VideoTransitionPlanner.TransitionSpec("fade", 0.04),
                planner.plan("切", 4, 4));
        assertEquals(new VideoTransitionPlanner.TransitionSpec("dissolve", 0.45),
                planner.plan("叠化", 4, 4));
        assertEquals(new VideoTransitionPlanner.TransitionSpec("dissolve", 0.35),
                planner.plan("", 4, 4));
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
}
