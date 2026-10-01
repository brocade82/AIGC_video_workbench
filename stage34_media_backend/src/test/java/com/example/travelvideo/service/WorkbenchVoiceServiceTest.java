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
