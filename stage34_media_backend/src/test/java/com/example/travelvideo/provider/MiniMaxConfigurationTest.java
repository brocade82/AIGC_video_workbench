package com.example.travelvideo.provider;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniMaxConfigurationTest {
    @Test
    void bindsMiniMaxVideoConfiguration() {
        try (var context = new SpringApplicationBuilder(TestConfiguration.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off")
                .run()) {
            MiniMaxAIConfigProperties properties = context.getBean(MiniMaxAIConfigProperties.class);
            assertEquals("MiniMax-H3", properties.getVideo().getModel());
            assertEquals("768P", properties.getVideo().getResolution());
            assertEquals("adaptive", properties.getVideo().getRatio());
            assertEquals("https://api.minimaxi.com", properties.getBaseUrl());
            assertTrue(properties.getVideo().getCreatePath().endsWith("/v2/video_generation"));
            assertTrue(properties.getVideo().getQueryPath().endsWith("/v2/query/video_generation"));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MiniMaxAIConfigProperties.class)
    static class TestConfiguration {
    }
}
