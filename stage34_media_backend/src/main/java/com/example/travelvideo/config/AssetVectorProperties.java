package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "workbench.asset-vector")
public class AssetVectorProperties {
    private boolean enabled = false;
    /** 完整的 embeddings 请求地址，兼容 {model,input} -> {data:[{embedding:[]}]} 格式。 */
    private String endpoint = "";
    private String apiKey = "";
    private String model = "";
    private int timeoutMs = 30000;
    public boolean isConfigured() { return enabled && !endpoint.isBlank() && !model.isBlank(); }
}
