package com.example.travelvideo.provider;

import com.example.travelvideo.config.WorkbenchMusicApiConfigProperties;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class FunMusicConfigurationTest {
    @Test void unconfiguredApplicationLeavesFunMusicDisabled() throws Exception {
        var config = bind(new MockEnvironment());
        assertEquals("fun-music-v1", config.getModel());
        assertEquals(600000, config.getTimeoutMs());
        assertFalse(new FunMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner()).isConfigured());
    }

    @Test void backendEnvironmentEnablesMusicWithConsoleBaseUrl() throws Exception {
        var config = bind(new MockEnvironment()
                .withProperty("MUSIC_API_BASE_URL", "https://ws-fixture.cn-beijing.maas.aliyuncs.com/compatible-mode/v1")
                .withProperty("MUSIC_API_KEY", "fixture-key")
                .withProperty("MUSIC_API_MODEL", "fun-music-preview")
                .withProperty("MUSIC_API_TIMEOUT_MS", "450000"));
        var provider = new FunMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner());
        assertTrue(provider.isConfigured());
        assertEquals("fun-music-preview", config.getModel());
        assertEquals(450000, config.getTimeoutMs());
        assertEquals("https://ws-fixture.cn-beijing.maas.aliyuncs.com/api/v1/services/audio/music/generation",
                provider.endpoint().toString());
    }

    private WorkbenchMusicApiConfigProperties bind(MockEnvironment environment) throws Exception {
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(source -> environment.getPropertySources().addLast(source));
        return Binder.get(environment).bind("workbench.music-api", Bindable.of(WorkbenchMusicApiConfigProperties.class))
                .orElseThrow(() -> new IllegalStateException("音乐配置未绑定"));
    }
}
