package com.example.travelvideo.provider;

import com.example.travelvideo.config.ImageModuleProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class ImageModuleConfigurationTest {
    @Test void bindsDocumentedMappingsAndLeavesEmptyConfigurationDisabled() throws Exception {
        assertFalse(new ImageModuleProperties().isConfigured());
        var yaml = new ByteArrayResource("""
            workbench:
              images:
                enabled: true
                base-url: http://127.0.0.1:18080
                workflow: 'D:/workflows/image_api.json'
                output-node: '9'
                input-mappings:
                  prompt: '6.text'
                  '[negativePrompt]': '7.text'
                  seed: '3.seed'
                  width: '5.width'
                  height: '5.height'
                  '[batchSize]': '5.batch_size'
            """.getBytes(StandardCharsets.UTF_8));
        var environment = new StandardEnvironment();
        new YamlPropertySourceLoader().load("fixture", yaml).forEach(source -> environment.getPropertySources().addFirst(source));
        var config = Binder.get(environment).bind("workbench.images", Bindable.of(ImageModuleProperties.class))
                .orElseThrow(() -> new IllegalStateException("配置未绑定"));
        assertTrue(config.isConfigured());
        assertEquals("7.text", config.getInputMappings().get("negativePrompt"));
        assertEquals("5.batch_size", config.getInputMappings().get("batchSize"));
        config.getInputMappings().put("prompt", "");
        assertFalse(config.isConfigured());
    }

    @Test void productionUsesSeparateImagePortAndDemoStaysDisabled() throws Exception {
        var environment = new MockEnvironment();
        var loader = new YamlPropertySourceLoader();
        loader.load("application", new ClassPathResource("application.yml"))
                .forEach(source -> environment.getPropertySources().addFirst(source));
        var config = Binder.get(environment).bind("workbench.images", Bindable.of(ImageModuleProperties.class))
                .orElseThrow(() -> new IllegalStateException("配置未绑定"));
        assertTrue(config.isConfigured());
        assertEquals("http://127.0.0.1:18191", config.getBaseUrl());
        assertNotEquals(environment.getProperty("comfyui.new-base-url"), config.getBaseUrl());
        assertEquals("classpath:comfyui/sdxl_t2i_api.json", config.getWorkflow());
        assertEquals("3.text", config.getInputMappings().get("prompt"));
        assertEquals("4.text", config.getInputMappings().get("negativePrompt"));
        assertEquals("8", config.getOutputNode());
        loader.load("demo", new ClassPathResource("application-demo.yml"))
                .forEach(source -> environment.getPropertySources().addFirst(source));
        var demo = Binder.get(environment).bind("workbench.images", Bindable.of(ImageModuleProperties.class))
                .orElseThrow(() -> new IllegalStateException("演示配置未绑定"));
        assertFalse(demo.isConfigured());
    }
}
