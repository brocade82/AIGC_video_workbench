package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import java.util.List;

/** 分镜计划时间码；媒体合成时仍按实际配音及转场安排最终时间线。 */
public final class StoryboardTimeline {
    private StoryboardTimeline() { }
    public static String requireType(String value) {
        String type = value == null || value.isBlank() ? "正片" : value.trim();
        if (!List.of("片头", "正片", "片尾").contains(type)) throw new IllegalArgumentException("镜头类型无效");
        return type;
    }
    public static String timecode(int seconds) { return "%02d:%02d".formatted(seconds / 60, seconds % 60); }
    public static void update(List<Storyboard> shots) {
        int elapsed = 0;
        for (Storyboard shot : shots) {
            shot.setStartTime(timecode(elapsed));
            elapsed += Math.max(1, shot.getDuration() == null ? 4 : shot.getDuration());
            shot.setEndTime(timecode(elapsed));
        }
    }
}
