package com.example.travelvideo.service;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.entity.Project;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkbenchMediaOptionsServiceTest {

    @Test
    void unconfiguredServicesCannotBeSelected() {
        MiniMaxAIConfigProperties config = new MiniMaxAIConfigProperties();
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(config, "api");

        assertEquals(WorkbenchMediaOptionsService.LOCAL, service.validateVideo(null));
        assertEquals(WorkbenchMediaOptionsService.EDGE, service.validateVoice(null));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVoice(WorkbenchMediaOptionsService.FUTURE_VOICE));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.FUTURE_VIDEO));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.MINIMAX));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> videos = (List<Map<String, Object>>) service.options().get("videoProviders");
        assertFalse((Boolean) videos.get(1).get("available"));
    }

    @Test
    void savedChoiceIsUsedEvenWhenGlobalDefaultDiffers() {
        MiniMaxAIConfigProperties config = new MiniMaxAIConfigProperties();
        config.setApiKey("configured-for-unit-test");
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(config, "api");
        Project project = new Project();
        project.setVoiceProvider(WorkbenchMediaOptionsService.EDGE);
        project.setVideoProvider(WorkbenchMediaOptionsService.LOCAL);

        assertEquals(WorkbenchMediaOptionsService.MINIMAX, service.validateVideo(null));
        assertEquals(WorkbenchMediaOptionsService.LOCAL, service.videoForProject(project));
        assertEquals(WorkbenchMediaOptionsService.EDGE, service.voiceForProject(project));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> videos = (List<Map<String, Object>>) service.options().get("videoProviders");
        assertTrue((Boolean) videos.get(1).get("available"));
    }
}
