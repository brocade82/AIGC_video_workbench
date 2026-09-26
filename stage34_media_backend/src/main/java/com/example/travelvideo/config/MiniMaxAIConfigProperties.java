package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "minimax.ai")
public class MiniMaxAIConfigProperties {
    private String apiKey;
    private String baseUrl = "https://api.minimaxi.com";
    private VideoConfig video = new VideoConfig();

    @Data
    public static class VideoConfig {
        private String createPath = "/v2/video_generation";
        private String queryPath = "/v2/query/video_generation";
        private String model = "MiniMax-H3";
        private String resolution = "768P";
        private String ratio = "adaptive";
        private int timeoutMs = 120000;
        private int pollIntervalMs = 10000;
        private int maxWaitMs = 1200000;
    }
}
