package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;

/** 只影响成片混音，不参与音乐生成或音轨缓存。 */
public record MusicMixSettings(String provider, int volumePercent, boolean duckingEnabled) {
    public MusicMixSettings {
        if (volumePercent < 0 || volumePercent > 200) {
            throw new IllegalArgumentException("背景音乐音量必须在 0–200% 之间");
        }
    }

    public static MusicMixSettings defaults(String provider) {
        return new MusicMixSettings(provider, "funmusic".equals(provider) ? 50 : 18, true);
    }

    public static MusicMixSettings fromProject(Project project) {
        var defaults = defaults(project.getMusicProvider());
        return new MusicMixSettings(project.getMusicProvider(),
                project.getMusicVolumePercent() == null ? defaults.volumePercent() : project.getMusicVolumePercent(),
                project.getMusicDuckingEnabled() == null || project.getMusicDuckingEnabled());
    }

    String duckingFilter() {
        return "funmusic".equals(provider)
                ? "threshold=0.060:ratio=3:attack=20:release=250"
                : "threshold=0.020:ratio=8:attack=20:release=350";
    }
}
