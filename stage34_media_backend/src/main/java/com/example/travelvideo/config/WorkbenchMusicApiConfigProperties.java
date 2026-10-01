package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 未来音乐平台适配器的后端配置；仅填写配置不会启用未实现的 API。 */
@Data
@Component
@ConfigurationProperties(prefix = "workbench.music-api")
public class WorkbenchMusicApiConfigProperties {
    private String baseUrl = "";
    private String apiKey = "";
    private String model = "";
    private int timeoutMs = 120000;
    private int pollIntervalMs = 5000;
    private int maxWaitMs = 600000;
}
