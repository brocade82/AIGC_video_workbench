package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 百度AI配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "baidu.ai")
public class BaiduAIConfigProperties {

    /**
     * 文心一言（ERNIE Bot）配置
     */
    private ErnieConfig ernie = new ErnieConfig();

    /**
     * 文心一格（ERNIE-ViLG）配置
     */
    private ErnieVilgConfig ernieVilg = new ErnieVilgConfig();

    @Data
    public static class ErnieConfig {
        /**
         * API Key
         */
        private String apiKey;

        /**
         * 聊天API地址
         */
        private String chatUrl = "https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/chat/completions";

        /**
         * 模型名称
         */
        private String model = "ERNIE-4.0-8K";

        /**
         * 请求超时时间（毫秒）
         */
        private int timeoutMs = 30000;
    }

    @Data
    public static class ErnieVilgConfig {
        /**
         * API Key
         */
        private String apiKey;

        /**
         * 文生图API地址
         */
        private String imageUrl = "https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/text2image/sd_xl";

        /**
         * 模型名称
         */
        private String model = "sd_xl";

        /**
         * 请求超时时间（毫秒）
         */
        private int timeoutMs = 60000;
    }
}
