package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.provider.EdgeTtsAudioProvider;
import com.example.travelvideo.provider.XfyunTtsAudioProvider;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkbenchVoiceServiceTest {
    @Test
    void fixedVoiceReachesEdgeAndCachesDoNotReuseOtherVoicesOrCustomUploads() throws Exception {
        var options = new WorkbenchMediaOptionsService(new com.example.travelvideo.config.MiniMaxAIConfigProperties(),
                new com.example.travelvideo.config.ComfyUiConfigProperties(),
                new com.example.travelvideo.config.XfyunTtsConfigProperties(), "api", java.util.List.of());
        var edge = mock(EdgeTtsAudioProvider.class);
        var xfyun = mock(XfyunTtsAudioProvider.class);
        var service = new WorkbenchVoiceService(options, edge, xfyun);
        var project = new Project(); project.setVoiceProvider("edge"); project.setVoiceLanguage("zh");
        project.setVoiceName("zh-CN-YunyangNeural");
        Path base = Path.of("data/projects/p1").toAbsolutePath();
        Path malePath = service.generatedPath(project, base, 1);
        service.generateVoice(project, "欢迎来到浙江。", "欢快", malePath.toString(), 5.0);
        verify(edge).generateVoice("欢迎来到浙江。", "欢快", malePath.toString(), 5.0, "zh", "zh-CN-YunyangNeural");
        assertTrue(service.isOtherGeneratedVoice(base.resolve("scene_1_voice.mp3"), malePath, 1));
        project.setVoiceName("zh-CN-XiaoxiaoNeural");
        Path femalePath = service.generatedPath(project, base, 1);
        assertTrue(service.isOtherGeneratedVoice(malePath, femalePath, 1));
        assertFalse(service.isOtherGeneratedVoice(femalePath, femalePath, 1));
        assertFalse(service.isOtherGeneratedVoice(base.resolve("scene_1_custom_voice_test.wav"), femalePath, 1));
        project.setVoiceName("auto");
        Path autoPath = service.generatedPath(project, base, 1);
        assertEquals("scene_1_voice.mp3", autoPath.getFileName().toString());
        assertTrue(service.isOtherGeneratedVoice(femalePath, autoPath, 1));
        project.setVoiceLanguage("en"); project.setVoiceName("en-US-GuyNeural");
        Path englishPath = service.generatedPath(project, base, 1);
        service.generateVoice(project, "Welcome to Zhejiang.", "温暖", englishPath.toString(), 5.0);
        verify(edge).generateVoice("Welcome to Zhejiang.", "温暖", englishPath.toString(), 5.0, "en", "en-US-GuyNeural");
        assertTrue(service.isOtherGeneratedVoice(femalePath, englishPath, 1));
    }

    @Test
    void englishIsPassedToSelectedProviderAndHasItsOwnCacheFile() throws Exception {
        var options = mock(WorkbenchMediaOptionsService.class);
        var edge = mock(EdgeTtsAudioProvider.class);
        var xfyun = mock(XfyunTtsAudioProvider.class);
        var service = new WorkbenchVoiceService(options, edge, xfyun);
        var project = new Project(); project.setVoiceLanguage("en");
        when(options.voiceForProject(project)).thenReturn("edge");
        Path base = Path.of("data/projects/p1").toAbsolutePath();
        Path output = service.generatedPath(project, base, 1);
        assertEquals("scene_1_voice_en.mp3", output.getFileName().toString());
        assertTrue(service.isOtherGeneratedVoice(base.resolve("scene_1_voice.mp3"), output, 1));
        assertFalse(service.isOtherGeneratedVoice(base.resolve("scene_1_custom_voice_test.wav"), output, 1));
        service.generateVoice(project, "Welcome to Zhejiang.", "温暖", output.toString(), 6.0);
        verify(edge).generateVoice("Welcome to Zhejiang.", "温暖", output.toString(), 6.0, "en");
        when(options.voiceForProject(project)).thenReturn("xfyun");
        Path xfyunPath = service.generatedPath(project, base, 1);
        assertEquals("scene_1_voice_xfyun_en.wav", xfyunPath.getFileName().toString());
        service.generateVoice(project, "Welcome to Zhejiang.", "温暖", xfyunPath.toString(), 6.0);
        verify(xfyun).generateVoice("Welcome to Zhejiang.", xfyunPath.toString(), "en");
    }
    @Test
    void selectedProjectProviderControlsActualSynthesisAndCachePath() throws Exception {
        WorkbenchMediaOptionsService options = mock(WorkbenchMediaOptionsService.class);
        EdgeTtsAudioProvider edge = mock(EdgeTtsAudioProvider.class);
        XfyunTtsAudioProvider xfyun = mock(XfyunTtsAudioProvider.class);
        WorkbenchVoiceService service = new WorkbenchVoiceService(options, edge, xfyun);
        Project project = new Project();
        Path base = Path.of("data", "projects", "p1").toAbsolutePath();

        when(options.voiceForProject(project)).thenReturn(WorkbenchMediaOptionsService.XFYUN);
        Path xfyunPath = service.generatedPath(project, base, 1);
        assertTrue(xfyunPath.toString().endsWith("scene_1_voice_xfyun.wav"));
        service.generateVoice(project, "你好", "温暖", xfyunPath.toString(), 6.0);
        verify(xfyun).generateVoice("你好", xfyunPath.toString());

        when(options.voiceForProject(project)).thenReturn(WorkbenchMediaOptionsService.EDGE);
        Path edgePath = service.generatedPath(project, base, 1);
        assertTrue(edgePath.toString().endsWith("scene_1_voice.mp3"));
        assertTrue(service.isOtherGeneratedVoice(xfyunPath, edgePath, 1));
        assertFalse(service.isOtherGeneratedVoice(edgePath, edgePath, 1));
        assertTrue(service.isOtherGeneratedVoice(base.resolve("scene_1_voice.wav"), edgePath, 1));
        assertTrue(service.isOtherGeneratedVoice(base.resolve("scene_1_voice.wav"), xfyunPath, 1));
        service.generateVoice(project, "你好", "温暖", edgePath.toString(), 6.0);
        verify(edge).generateVoice("你好", "温暖", edgePath.toString(), 6.0);
        assertEquals("Edge TTS", service.label(project));
    }
}
