package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 将阶段二的转场描述转换为 FFmpeg xfade 参数，并限制转场占用的镜头时长。
 */
@Service
public class VideoTransitionPlanner {

    private static final double HARD_CUT_BLEND_SECONDS = 0.04;

    public TransitionSpec plan(String transition, double fromDuration, double toDuration) {
        if (fromDuration <= 0 || toDuration <= 0) {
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

        double maxAllowed = Math.min(fromDuration, toDuration) * 0.20;
        double duration = Math.min(preferredDuration, maxAllowed);
        return new TransitionSpec(ffmpegType, duration);
    }

    public double timelineDuration(List<Integer> sceneDurations, List<TransitionSpec> transitions) {
        if (sceneDurations.isEmpty()) {
            return 0;
        }
        if (transitions.size() != sceneDurations.size() - 1) {
            throw new IllegalArgumentException("转场数量必须比分镜数量少 1");
        }

        double duration = sceneDurations.stream().mapToDouble(Integer::doubleValue).sum();
        duration -= transitions.stream().mapToDouble(TransitionSpec::durationSeconds).sum();
        return duration;
    }

    public record TransitionSpec(String ffmpegType, double durationSeconds) {
    }
}
