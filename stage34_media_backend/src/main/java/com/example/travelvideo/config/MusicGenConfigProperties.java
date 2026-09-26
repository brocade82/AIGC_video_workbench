package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * MusicGen 本地 AI 音乐生成配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "musicgen")
public class MusicGenConfigProperties {

    /**
     * Python 解释器路径
     */
    private String pythonPath = "python";

    /**
     * MusicGen 生成脚本路径
     */
    private String scriptPath = "scripts/musicgen_generate.py";

    /**
     * 默认模型
     */
    private String model = "facebook/musicgen-small";

    /**
     * 请求超时时间（毫秒）
     */
    private int timeoutMs = 300000;
}