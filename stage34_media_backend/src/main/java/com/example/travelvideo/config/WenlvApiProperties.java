package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 项目A（浙江文旅AI生成系统）API配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "wenlv.api")
public class WenlvApiProperties {

    /**
     * 项目A API基础URL，例如 http://localhost:8080
     */
    private String baseUrl = "http://localhost:8080";

    /**
     * 文案分镜生成接口路径
     */
    private String generatePath = "/api/generate";

    /**
     * 可选项列表接口路径
     */
    private String optionsPath = "/api/options";

    /**
     * 健康检查接口路径
     */
    private String healthPath = "/api/health";

    /**
     * 请求超时时间（毫秒）
     */
    private int timeoutMs = 3600000;
}
