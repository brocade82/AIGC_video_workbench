package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 工作台 FunMusic 适配器配置；密钥仅从后端配置读取。 */
@Data
@Component
@ConfigurationProperties(prefix = "workbench.music-api")
public class WorkbenchMusicApiConfigProperties {
    private String baseUrl = "";
    private String apiKey = "";
    private String model = "fun-music-v1";
    private int timeoutMs = 600000;
    private int pollIntervalMs = 5000;
    private int maxWaitMs = 600000;
}
