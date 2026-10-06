package com.example.travelvideo.provider;

import com.example.travelvideo.config.VideoDbMusicConfigProperties;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import com.example.travelvideo.service.VideoDbMusicPromptService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class VideoDbMusicConfigurationTest {
    @Test void missingKeyLeavesVideoDbDisabledWithOfficialApiDefaults() throws Exception {
        var config = bind(new MockEnvironment());
        assertEquals("https://api.videodb.io", config.getBaseUrl()); assertEquals("default", config.getCollectionId());
        assertEquals(600000, config.getMaxWaitMs()); assertEquals(5000, config.getPollIntervalMs());
        var provider = new VideoDbMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner(), new VideoDbMusicPromptService(config));
        assertFalse(provider.isConfigured()); assertTrue(provider.configurationMessage().contains("VIDEODB_API_KEY"));
    }

    @Test void independentEnvironmentBindsKeyCollectionAndPollingSettings() throws Exception {
        var config = bind(new MockEnvironment().withProperty("VIDEODB_API_KEY", "fixture-videodb-key")
                .withProperty("MUSIC_API_KEY", "other-platform-key")
                .withProperty("VIDEODB_COLLECTION_ID", "c-fixture")
                .withProperty("VIDEODB_API_BASE_URL", "https://api.fixture.example")
                .withProperty("VIDEODB_TIMEOUT_MS", "450000")
                .withProperty("VIDEODB_POLL_INTERVAL_MS", "1000")
                .withProperty("VIDEODB_MAX_WAIT_MS", "900000"));
        assertEquals("fixture-videodb-key", config.getApiKey()); assertEquals("c-fixture", config.getCollectionId());
        assertEquals(450000, config.getTimeoutMs()); assertEquals(1000, config.getPollIntervalMs()); assertEquals(900000, config.getMaxWaitMs());
        assertTrue(new VideoDbMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner(), new VideoDbMusicPromptService(config)).isConfigured());
    }

    @Test void translationReusesLlmConfigAndExplicitOverrideDoesNotAffectMusicCredentials() throws Exception {
        MockEnvironment environment = new MockEnvironment().withProperty("LLM_API_BASE", "https://llm.fixture/v1")
                .withProperty("LLM_API_KEY", "existing-llm-key").withProperty("LLM_MODEL", "existing-model")
                .withProperty("VIDEODB_API_KEY", "music-key");
        var defaults = bind(environment);
        assertEquals("existing-llm-key", defaults.getPromptTranslation().getApiKey());
        assertEquals("https://llm.fixture/v1", defaults.getPromptTranslation().getBaseUrl());
        assertEquals("existing-model", defaults.getPromptTranslation().getModel());
        environment.withProperty("VIDEODB_TRANSLATION_API_KEY", "separate-llm-key")
                .withProperty("VIDEODB_TRANSLATION_API_BASE", "https://another.fixture/v1")
                .withProperty("VIDEODB_TRANSLATION_MODEL", "translation-model");
        var explicit = bind(environment);
        assertEquals("separate-llm-key", explicit.getPromptTranslation().getApiKey());
        assertEquals("translation-model", explicit.getPromptTranslation().getModel());
        assertEquals("music-key", explicit.getApiKey());
    }

    private VideoDbMusicConfigProperties bind(MockEnvironment environment) throws Exception {
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(source -> environment.getPropertySources().addLast(source));
        return Binder.get(environment).bind("workbench.videodb-music", Bindable.of(VideoDbMusicConfigProperties.class))
                .orElseThrow(() -> new IllegalStateException("VideoDB 配置未绑定"));
    }
}
