package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import java.util.List;

/** ComfyUI settings. Null legacy columns retain the original workflow defaults. */
public record VideoGenerationSettings(int fps, int steps, long seed) {
    public static final long MAX_SAFE_SEED = 9007199254740991L;
    public VideoGenerationSettings {
        if (!List.of(24, 25, 30).contains(fps)) throw new IllegalArgumentException("生成帧率只支持 24、25、30 FPS");
        if (steps < 1 || steps > 50) throw new IllegalArgumentException("采样步数必须在 1–50 之间");
        if (seed < -1 || seed > MAX_SAFE_SEED) throw new IllegalArgumentException("种子必须为 -1（随机）或 0–9007199254740991 的整数");
    }
    public static VideoGenerationSettings defaults() { return new VideoGenerationSettings(24, 20, -1); }
    public static VideoGenerationSettings of(Integer fps, Integer steps, Long seed) {
        return new VideoGenerationSettings(fps == null ? 24 : fps, steps == null ? 20 : steps, seed == null ? -1 : seed);
    }
    public static VideoGenerationSettings from(Project project) {
        return project == null ? defaults() : of(project.getVideoFps(), project.getVideoSteps(), project.getVideoSeed());
    }
    public void apply(Project project) { project.setVideoFps(fps); project.setVideoSteps(steps); project.setVideoSeed(seed); }
    public boolean isDefault() { return equals(defaults()); }
}
