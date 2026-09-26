package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VideoMotionTailPlannerTest {

    private final VideoMotionTailPlanner planner = new VideoMotionTailPlanner();

    @Test
    void plansMotionTailForShortApiVideo() {
        VideoMotionTailPlanner.MotionTailPlan plan = planner.plan(4.46, 11).orElseThrow();

        assertEquals(0.35, plan.transitionDuration(), 0.0001);
        assertEquals(4.11, plan.transitionOffset(), 0.0001);
        assertEquals(6.89, plan.tailDuration(), 0.0001);
        assertTrue(plan.zoomStep() > 0);
    }

    @Test
    void skipsTailWhenSourceAlreadyCoversScene() {
        assertTrue(planner.plan(6, 6).isEmpty());
        assertTrue(planner.plan(8, 6).isEmpty());
    }

    @Test
    void limitsTransitionForVeryShortSource() {
        VideoMotionTailPlanner.MotionTailPlan plan = planner.plan(1, 4).orElseThrow();

        assertEquals(0.20, plan.transitionDuration(), 0.0001);
        assertEquals(0.80, plan.transitionOffset(), 0.0001);
        assertEquals(3.20, plan.tailDuration(), 0.0001);
    }
}
