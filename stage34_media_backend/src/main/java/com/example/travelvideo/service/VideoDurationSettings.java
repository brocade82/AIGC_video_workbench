package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;

import java.util.List;
import java.util.stream.IntStream;

/** 用户目标时长与现有阶段二时长档位之间的兼容处理。 */
public final class VideoDurationSettings {
    private static final List<Integer> STAGE2_SECONDS = List.of(15, 30, 60, 90, 180);

    private VideoDurationSettings() { }

    public static List<String> choices() {
        return IntStream.rangeClosed(1, 12).mapToObj(i -> label(i * 15)).toList();
    }

    public static String label(int seconds) {
        return seconds == 180 ? "3min" : seconds + "s";
    }

    public static int seconds(String value) {
        if (value == null || value.isBlank()) return 30;
        String normalized = value.trim();
        if ("3min".equals(normalized)) return 180;
        if (!normalized.matches("\\d+s")) {
            throw new IllegalArgumentException("目标时长请选择 15 秒到 3 分钟，以 15 秒递增");
        }
        int seconds;
        try {
            seconds = Integer.parseInt(normalized.substring(0, normalized.length() - 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("目标时长无效");
        }
        if (seconds < 15 || seconds > 180 || seconds % 15 != 0) {
            throw new IllegalArgumentException("目标时长请选择 15 秒到 3 分钟，以 15 秒递增");
        }
        return seconds;
    }

    public static String normalize(String value) {
        return label(seconds(value));
    }

    public static String stage2Duration(String value) {
        int requested = seconds(value);
        int nearest = 15;
        for (int candidate : STAGE2_SECONDS) {
            if (Math.abs(candidate - requested) <= Math.abs(nearest - requested)) nearest = candidate;
        }
        return label(nearest);
    }

    public static String stage2Materials(String duration, String materials) {
        String original = materials == null ? "" : materials;
        int requested = seconds(duration);
        if (seconds(stage2Duration(duration)) == requested) return original;
        return original + (original.isBlank() ? "" : "\n\n")
                + "视频实际目标时长为 " + requested + " 秒。请按此目标控制旁白长度和内容节奏，"
                + "镜头时长将由工作台按实际目标分配。";
    }

    public static void fitGeneratedShots(String duration, List<Storyboard> shots) {
        int requested = seconds(duration);
        if (!shots.isEmpty() && shots.stream().mapToInt(s -> s.getDuration() == null ? 0 : s.getDuration()).sum() == requested) return;
        if (requested == seconds(stage2Duration(duration)) || shots.isEmpty()) return;
        if (shots.size() > requested) throw new IllegalArgumentException("分镜过多，无法分配目标时长");
        int base = requested / shots.size();
        int remainder = requested % shots.size();
        for (int i = 0; i < shots.size(); i++) shots.get(i).setDuration(base + (i < remainder ? 1 : 0));
    }
}
