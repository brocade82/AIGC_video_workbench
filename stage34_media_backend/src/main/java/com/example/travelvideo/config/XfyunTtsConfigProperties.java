package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "xfyun.tts")
public class XfyunTtsConfigProperties {
    private String endpoint = "wss://tts-api.xfyun.cn/v2/tts";
    private String appId = "";
    private String apiKey = "";
    private String apiSecret = "";
    private String voice = "xiaoyan";
    /** 已在讯飞控制台授权的英文音色；未设置时仅提供中文选项。 */
    private String englishVoice = "";
    private int timeoutMs = 60000;

    public boolean isConfigured() {
        return appId != null && !appId.isBlank()
                && apiKey != null && !apiKey.isBlank()
                && apiSecret != null && !apiSecret.isBlank()
                && voice != null && !voice.isBlank();
    }
}
