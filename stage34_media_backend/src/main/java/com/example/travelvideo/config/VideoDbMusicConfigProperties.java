package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** VideoDB 使用独立凭据，不复用其他音乐平台的 Key。 */
@Data
@Component
@ConfigurationProperties(prefix = "workbench.videodb-music")
public class VideoDbMusicConfigProperties {
    private String baseUrl = "https://api.videodb.io";
    private String apiKey = "";
    private String collectionId = "default";
    private int timeoutMs = 600000;
    private int pollIntervalMs = 5000;
    private int maxWaitMs = 600000;
    private PromptTranslation promptTranslation = new PromptTranslation();

    /** 仅转换 VideoDB 的非英文音乐描述；可复用已有文案模型的配置。 */
    @Data
    public static class PromptTranslation {
        private String baseUrl = "https://api.deepseek.com/v1";
        private String apiKey = "";
        private String model = "deepseek-flash";
        private int timeoutMs = 180000;
    }
}
