package com.example.travelvideo.service;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.entity.Project;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** 首次创建项目时选择媒体服务；新服务接入时在这里注册选项。 */
@Service
public class WorkbenchMediaOptionsService {
    public static final String EDGE = "edge";
    public static final String MINIMAX = "minimax";
    public static final String LOCAL = "local";
    public static final String FUTURE_VOICE = "future-voice";
    public static final String FUTURE_VIDEO = "future-video";

    private final MiniMaxAIConfigProperties minimax;
    private final String mediaMode;

    public WorkbenchMediaOptionsService(
            MiniMaxAIConfigProperties minimax,
            @Value("${workbench.media-mode:api}") String mediaMode) {
        this.minimax = minimax;
        this.mediaMode = mediaMode;
    }

    public Map<String, Object> options() {
        return Map.of(
                "voiceProviders", List.of(
                        option(EDGE, "Edge TTS", true, "当前工作台配音服务"),
                        option(FUTURE_VOICE, "新配音 API", false, "尚未接入")),
                "videoProviders", List.of(
                        option(LOCAL, "本地图像合成", true, "以素材图片合成视频"),
                        option(MINIMAX, "MiniMax 图生视频", minimaxConfigured(),
                                minimaxConfigured() ? "已配置" : "未配置 MiniMax API Key"),
                        option(FUTURE_VIDEO, "新视频 API", false, "尚未接入")),
                "defaultVoiceProvider", EDGE,
                "defaultVideoProvider", defaultVideoProvider());
    }

    public String voiceForProject(Project project) {
        return validateVoice(project.getVoiceProvider());
    }

    public String videoForProject(Project project) {
        return validateVideo(project.getVideoProvider());
    }

    public String validateVoice(String value) {
        String selected = value == null || value.isBlank() ? EDGE : value.trim();
        if (EDGE.equals(selected)) return EDGE;
        if (FUTURE_VOICE.equals(selected)) {
            throw new IllegalArgumentException("新配音 API 尚未接入，当前不可选择");
        }
        throw new IllegalArgumentException("不支持的配音服务: " + selected);
    }

    public String validateVideo(String value) {
        String selected = value == null || value.isBlank() ? defaultVideoProvider() : value.trim();
        if (LOCAL.equals(selected)) return LOCAL;
        if (MINIMAX.equals(selected)) {
            if (!minimaxConfigured()) {
                throw new IllegalArgumentException("MiniMax API Key 未配置，当前不可选择");
            }
            return MINIMAX;
        }
        if (FUTURE_VIDEO.equals(selected)) {
            throw new IllegalArgumentException("新视频 API 尚未接入，当前不可选择");
        }
        throw new IllegalArgumentException("不支持的视频服务: " + selected);
    }

    private String defaultVideoProvider() {
        boolean apiMode = "api".equalsIgnoreCase(mediaMode) || "real".equalsIgnoreCase(mediaMode);
        return apiMode && minimaxConfigured() ? MINIMAX : LOCAL;
    }

    private boolean minimaxConfigured() {
        return minimax.getApiKey() != null && !minimax.getApiKey().isBlank();
    }

    private Map<String, Object> option(String id, String label, boolean available, String description) {
        return Map.of("id", id, "label", label, "available", available, "description", description);
    }
}
