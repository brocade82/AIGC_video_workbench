package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import java.util.List;
import java.util.Map;

/** 项目输出规格；ComfyUI 按此规格生成并保存视频，FFmpeg 使用相同画布。 */
public record VideoOutputSettings(String aspectRatio, String resolution, String fitMode) {
    public VideoOutputSettings {
        aspectRatio = value(aspectRatio, "16:9");
        resolution = value(resolution, "720P").toUpperCase(java.util.Locale.ROOT);
        fitMode = value(fitMode, "cover");
        if (!List.of("16:9", "9:16", "1:1").contains(aspectRatio))
            throw new IllegalArgumentException("宽高比只支持 16:9、9:16、1:1");
        if (!List.of("480P", "720P", "1080P", "2K").contains(resolution))
            throw new IllegalArgumentException("输出分辨率只支持 480P、720P、1080P、2K");
        if (!List.of("cover", "contain").contains(fitMode))
            throw new IllegalArgumentException("画面适配方式只支持 cover、contain");
    }

    private static String value(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    public static VideoOutputSettings from(Project project) {
        return project == null ? new VideoOutputSettings(null, null, null)
                : new VideoOutputSettings(project.getAspectRatio(), project.getOutputResolution(), project.getFitMode());
    }

    public void apply(Project project) {
        project.setAspectRatio(aspectRatio);
        project.setOutputResolution(resolution);
        project.setFitMode(fitMode);
    }

    private int shortSide() { return switch (resolution) { case "2K" -> 1440; case "1080P" -> 1080; case "480P" -> 480; default -> 720; }; }
    private int longSide() { return switch (resolution) { case "2K" -> 2560; case "1080P" -> 1920; case "480P" -> 854; default -> 1280; }; }
    public int width() { return "16:9".equals(aspectRatio) ? longSide() : shortSide(); }
    public int height() { return "9:16".equals(aspectRatio) ? longSide() : shortSide(); }
    public String canvasSize() { return width() + "x" + height(); }
    public boolean legacyFraming() { return "16:9".equals(aspectRatio) && "cover".equals(fitMode); }

    public String scaleFilter() {
        String size = width() + ":" + height();
        return "contain".equals(fitMode)
                ? "scale=" + size + ":force_original_aspect_ratio=decrease,pad=" + size + ":(ow-iw)/2:(oh-ih)/2:color=black,setsar=1"
                : "scale=" + size + ":force_original_aspect_ratio=increase,crop=" + size + ",setsar=1";
    }

    public String framingPrompt() {
        return switch (aspectRatio) {
            case "9:16" -> "9:16 竖屏构图，主要主体完整保留在画面中央区域，避免关键元素分散在左右边缘";
            case "1:1" -> "1:1 方形构图，主要主体完整，画面均衡，关键元素位于画面内部";
            default -> "16:9 横屏构图，主体完整，空间关系清晰";
        };
    }

    public static Map<String, Object> options() {
        return Map.of("aspectRatios", List.of(
                Map.of("id", "16:9", "label", "横屏 16:9"),
                Map.of("id", "9:16", "label", "竖屏 9:16"),
                Map.of("id", "1:1", "label", "方形 1:1")),
                "resolutions", List.of("480P", "720P", "1080P", "2K"),
                "fitModes", List.of(Map.of("id", "cover", "label", "裁切铺满"),
                        Map.of("id", "contain", "label", "完整保留并补边")),
                "defaultAspectRatio", "16:9", "defaultResolution", "720P", "defaultFitMode", "cover");
    }
}
