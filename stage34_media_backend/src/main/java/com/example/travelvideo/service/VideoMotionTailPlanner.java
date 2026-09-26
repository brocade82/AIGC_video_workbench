package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 当 API 视频短于配音镜头时，规划尾帧轻推近所需的转场、延长和缩放参数。
 */
@Service
public class VideoMotionTailPlanner {

    private static final double TARGET_ZOOM_DELTA = 0.06;
    private static final double FPS = 25.0;

    public Optional<MotionTailPlan> plan(double sourceDuration, double renderDuration) {
        if (sourceDuration <= 0 || renderDuration <= sourceDuration + 0.04) {
            return Optional.empty();
        }

        double transitionDuration = Math.min(0.35, sourceDuration * 0.20);
        double transitionOffset = sourceDuration - transitionDuration;
        double tailDuration = renderDuration - sourceDuration + transitionDuration;
        double zoomStep = TARGET_ZOOM_DELTA / Math.max(1.0, tailDuration * FPS);
        return Optional.of(new MotionTailPlan(
                transitionDuration,
                transitionOffset,
                tailDuration,
                zoomStep));
    }

    public record MotionTailPlan(
            double transitionDuration,
            double transitionOffset,
            double tailDuration,
            double zoomStep
    ) {
    }
}
