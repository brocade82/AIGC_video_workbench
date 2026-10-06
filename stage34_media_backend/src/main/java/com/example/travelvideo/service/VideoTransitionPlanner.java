package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 将阶段二的转场描述转换为 FFmpeg xfade 参数，并限制转场占用的镜头时长。
 */
@Service
public class VideoTransitionPlanner {

    public static final int FRAMES_PER_SECOND = 25;
    private static final double HARD_CUT_BLEND_SECONDS = 0.04;

    public TransitionSpec plan(String transition, double fromDuration, double toDuration) {
        if (!Double.isFinite(fromDuration) || !Double.isFinite(toDuration)
                || fromDuration <= 0 || toDuration <= 0) {
            throw new IllegalArgumentException("相邻镜头时长必须大于 0");
        }

        String normalized = transition == null
                ? ""
                : transition.trim().toLowerCase(Locale.ROOT);

        String ffmpegType;
        double preferredDuration;
        if (normalized.contains("叠") || normalized.contains("dissolve")) {
            ffmpegType = "dissolve";
            preferredDuration = 0.45;
        } else if (normalized.contains("淡") || normalized.contains("fade")) {
            ffmpegType = "fade";
            preferredDuration = 0.45;
        } else if (normalized.contains("左") || normalized.contains("slideleft")) {
            ffmpegType = "slideleft";
            preferredDuration = 0.35;
        } else if (normalized.contains("右") || normalized.contains("slideright")) {
            ffmpegType = "slideright";
            preferredDuration = 0.35;
        } else if (normalized.contains("切") || normalized.contains("cut")) {
            // xfade 不支持零时长；用约一帧的混合消除画面跳点和音频爆音。
            ffmpegType = "fade";
            preferredDuration = HARD_CUT_BLEND_SECONDS;
        } else {
            // 阶段二没有给出有效类型时，采用短叠化作为安全默认值。
            ffmpegType = "dissolve";
            preferredDuration = 0.35;
        }

        // 所有转场必须占用整数帧。0.45s 在 25 FPS 下只有 11.25 帧，
        // 若用小数秒累加偏移，后续短转场可能落在上一段最后一帧之后。
        long maxFrames = (long) Math.floor(Math.min(fromDuration, toDuration)
                * 0.20 * FRAMES_PER_SECOND + 1e-9);
        if (maxFrames < 1) {
            throw new IllegalArgumentException("镜头过短，无法安排至少一帧的转场");
        }
        long preferredFrames = Math.max(1, Math.round(preferredDuration * FRAMES_PER_SECOND));
        return new TransitionSpec(ffmpegType,
                secondsForFrames(Math.min(preferredFrames, maxFrames)));
    }

    public double timelineDuration(List<? extends Number> sceneDurations, List<TransitionSpec> transitions) {
        if (sceneDurations.isEmpty()) {
            if (!transitions.isEmpty()) {
                throw new IllegalArgumentException("没有分镜时不能存在转场");
            }
            return 0;
        }
        if (transitions.size() != sceneDurations.size() - 1) {
            throw new IllegalArgumentException("转场数量必须比分镜数量少 1");
        }

        long frames = sceneDurations.stream().mapToLong(value -> sceneFrameCount(value.doubleValue())).sum();
        frames -= transitions.stream().mapToLong(TransitionSpec::durationFrames).sum();
        return secondsForFrames(frames);
    }

    public long sceneFrameCount(double durationSeconds) {
        if (!Double.isFinite(durationSeconds) || durationSeconds <= 0) {
            throw new IllegalArgumentException("分镜时长必须大于 0");
        }
        return Math.max(1, Math.round(durationSeconds * FRAMES_PER_SECOND));
    }

    public static double secondsForFrames(long frames) {
        return frames / (double) FRAMES_PER_SECOND;
    }

    public record TransitionSpec(String ffmpegType, double durationSeconds) {
        public TransitionSpec {
            if (!Double.isFinite(durationSeconds) || durationSeconds <= 0) {
                throw new IllegalArgumentException("转场时长必须大于 0");
            }
            durationSeconds = secondsForFrames(Math.max(1,
                    Math.round(durationSeconds * FRAMES_PER_SECOND)));
        }

        public long durationFrames() {
            return Math.round(durationSeconds * FRAMES_PER_SECOND);
        }
    }
}
