package com.example.travelvideo.service;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.config.XfyunTtsConfigProperties;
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
    void offeredVoicesAreValidatedByLanguageAndCannotLeakIntoOtherProviders() {
        var service = new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of());
        var providers = (List<Map<String, Object>>) service.options().get("voiceProviders");
        var voices = (List<Map<String, String>>) providers.get(0).get("voices");
        assertEquals(6, voices.stream().filter(v -> "zh".equals(v.get("language"))).count());
        assertEquals(6, voices.stream().filter(v -> "en".equals(v.get("language"))).count());
        for (var voice : voices) {
            assertEquals(voice.get("id"), service.validateVoiceName("edge", voice.get("language"), voice.get("id")));
            assertThrows(IllegalArgumentException.class, () -> service.validateVoiceName("edge",
                    "zh".equals(voice.get("language")) ? "en" : "zh", voice.get("id")));
        }
        assertEquals("auto", service.validateVoiceName("edge", "zh", null));
        assertEquals("auto", service.validateVoiceName("xfyun", "zh", "auto"));
        assertThrows(IllegalArgumentException.class, () -> service.validateVoiceName("xfyun", "zh", "zh-CN-YunxiNeural"));
        assertThrows(IllegalArgumentException.class, () -> service.validateVoiceName("edge", "zh", "../../voice"));
    }

    @Test
    void scriptOnlyKeepsKnownChoicesAndMediaGenerationStillRequiresConfiguration() {
        var service = new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of());
        Project project = new Project();
        project.setVoiceProvider(service.scriptVoiceChoice("xfyun"));
        project.setVideoProvider(service.scriptVideoChoice("minimax"));
        project.setMusicProvider(service.scriptMusicChoice("none"));
        assertEquals("xfyun", project.getVoiceProvider());
        assertEquals("minimax", project.getVideoProvider());
        assertThrows(IllegalArgumentException.class, () -> service.voiceForProject(project));
        assertThrows(IllegalArgumentException.class, () -> service.videoForProject(project));
        assertThrows(IllegalArgumentException.class, () -> service.scriptVideoChoice("unknown"));
        assertThrows(IllegalArgumentException.class, () -> service.scriptVoiceChoice("unknown"));
        assertThrows(IllegalArgumentException.class, () -> service.scriptMusicChoice("unknown"));
    }

    @Test
    void englishAvailabilityMatchesEachConfiguredProvider() {
        var config = new XfyunTtsConfigProperties();
        config.setAppId("fixture"); config.setApiKey("fixture"); config.setApiSecret("fixture");
        var service = new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), config, "api", List.of());
        assertEquals("en", service.validateVoiceLanguage("edge", "en"));
        assertEquals("zh", service.validateVoiceLanguage("xfyun", null));
        assertThrows(IllegalArgumentException.class, () -> service.validateVoiceLanguage("xfyun", "en"));
        config.setEnglishVoice("authorized-english-fixture");
        assertEquals("en", service.validateVoiceLanguage("xfyun", "en"));
        assertThrows(IllegalArgumentException.class, () -> service.validateVoiceLanguage("edge", "fr"));
    }

    @Test
    void unconfiguredServicesCannotBeSelected() {
        MiniMaxAIConfigProperties config = new MiniMaxAIConfigProperties();
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(
                config, new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of());

        assertEquals(WorkbenchMediaOptionsService.LOCAL, service.validateVideo(null));
        assertEquals(WorkbenchMediaOptionsService.EDGE, service.validateVoice(null));
        assertEquals(WorkbenchMediaOptionsService.NO_MUSIC, service.validateMusic(null));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateMusic(WorkbenchMediaOptionsService.FUTURE_MUSIC));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVoice(WorkbenchMediaOptionsService.FUTURE_VOICE));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVoice(WorkbenchMediaOptionsService.XFYUN));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.FUTURE_VIDEO));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.MINIMAX));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo("comfyui-local"));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.COMFYUI_CLOUD));
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVideo(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> videos = (List<Map<String, Object>>) service.options().get("videoProviders");
        assertEquals(List.of(WorkbenchMediaOptionsService.LOCAL, WorkbenchMediaOptionsService.MINIMAX,
                WorkbenchMediaOptionsService.COMFYUI_CLOUD, WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW,
                "wan-video", "vidu-video"),
                videos.stream().map(option -> (String) option.get("id")).toList());
        assertFalse((Boolean) videos.get(1).get("available"));
        assertFalse((Boolean) videos.get(2).get("available"));
        assertFalse((Boolean) videos.get(3).get("available"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> music = (List<Map<String, Object>>) service.options().get("musicProviders");
        assertTrue((Boolean) music.get(0).get("available"));
        assertFalse((Boolean) music.get(1).get("available"));

        // 展示项不能通过直接提交 ID 进入文案或媒体生成流程。
        for (String group : List.of("musicProviders", "videoProviders", "voiceProviders")) {
            @SuppressWarnings("unchecked")
            var providers = (List<Map<String, Object>>) service.options().get(group);
            for (var provider : providers) {
                if (!"pending".equals(provider.get("status"))) continue;
                assertFalse((Boolean) provider.get("available"));
                String id = (String) provider.get("id");
                switch (group) {
                    case "musicProviders" -> {
                        assertThrows(IllegalArgumentException.class, () -> service.validateMusic(id));
                        assertThrows(IllegalArgumentException.class, () -> service.scriptMusicChoice(id));
                    }
                    case "videoProviders" -> {
                        assertThrows(IllegalArgumentException.class, () -> service.validateVideo(id));
                        assertThrows(IllegalArgumentException.class, () -> service.scriptVideoChoice(id));
                    }
                    case "voiceProviders" -> {
                        assertThrows(IllegalArgumentException.class, () -> service.validateVoice(id));
                        assertThrows(IllegalArgumentException.class, () -> service.scriptVoiceChoice(id));
                    }
                }
            }
        }
    }

    @Test
    void savedChoiceIsUsedEvenWhenGlobalDefaultDiffers() {
        MiniMaxAIConfigProperties config = new MiniMaxAIConfigProperties();
        config.setApiKey("configured-for-unit-test");
        ComfyUiConfigProperties comfyui = new ComfyUiConfigProperties();
        comfyui.setNewCloudBaseUrl("http://new-comfyui.invalid");
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(
                config, comfyui, new XfyunTtsConfigProperties(), "api", List.of());
        Project project = new Project();
        project.setVoiceProvider(WorkbenchMediaOptionsService.EDGE);
        project.setVideoProvider(WorkbenchMediaOptionsService.LOCAL);

        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.validateVideo(null));
        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.options().get("defaultVideoProvider"));
        assertEquals(WorkbenchMediaOptionsService.LOCAL, service.videoForProject(project));
        assertEquals(WorkbenchMediaOptionsService.MINIMAX, service.videoForProject(new Project()));
        assertEquals(WorkbenchMediaOptionsService.EDGE, service.voiceForProject(project));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> videos = (List<Map<String, Object>>) service.options().get("videoProviders");
        assertTrue((Boolean) videos.get(1).get("available"));
    }

    @Test
    void cloudComfyUiBecomesSelectableAfterAddressIsConfigured() {
        ComfyUiConfigProperties comfyui = new ComfyUiConfigProperties();
        comfyui.setCloudBaseUrl("http://127.0.0.1:8189");
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(
                new MiniMaxAIConfigProperties(), comfyui, new XfyunTtsConfigProperties(), "api", List.of());

        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD,
                service.validateVideo(WorkbenchMediaOptionsService.COMFYUI_CLOUD));
        assertTrue(service.isGeneratedVideo(WorkbenchMediaOptionsService.COMFYUI_CLOUD));
        assertFalse(service.isGeneratedVideo("comfyui-local"));
        assertFalse(service.isGeneratedVideo(WorkbenchMediaOptionsService.LOCAL));
    }

    @Test
    void oldAndNewComfyUiInstancesKeepSeparateSavedChoices() {
        ComfyUiConfigProperties comfyui = new ComfyUiConfigProperties();
        comfyui.setCloudBaseUrl("http://127.0.0.1:18189");
        comfyui.setNewCloudBaseUrl("http://127.0.0.1:18190");
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(
                new MiniMaxAIConfigProperties(), comfyui, new XfyunTtsConfigProperties(), "api", List.of());
        Project oldProject = new Project();
        oldProject.setVideoProvider(WorkbenchMediaOptionsService.COMFYUI_CLOUD);
        Project newProject = new Project();
        newProject.setVideoProvider(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW);

        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD, service.videoForProject(oldProject));
        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.videoForProject(newProject));
        assertTrue(service.isGeneratedVideo(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> videos = (List<Map<String, Object>>) service.options().get("videoProviders");
        assertTrue((Boolean) videos.get(2).get("available"));
        assertTrue((Boolean) videos.get(3).get("available"));
        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.validateVideo(null));
        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.options().get("defaultVideoProvider"));

        comfyui.setCloudBaseUrl("");
        assertThrows(IllegalArgumentException.class, () -> service.videoForProject(oldProject));
        assertEquals(WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW, service.videoForProject(newProject));
    }

    @Test
    void xfyunBecomesSelectableOnlyWithAllCredentials() {
        XfyunTtsConfigProperties xfyun = new XfyunTtsConfigProperties();
        xfyun.setAppId("test-app");
        xfyun.setApiKey("test-key");
        WorkbenchMediaOptionsService service = new WorkbenchMediaOptionsService(
                new MiniMaxAIConfigProperties(), new ComfyUiConfigProperties(), xfyun, "api", List.of());
        assertThrows(IllegalArgumentException.class,
                () -> service.validateVoice(WorkbenchMediaOptionsService.XFYUN));

        xfyun.setApiSecret("test-secret");
        assertEquals(WorkbenchMediaOptionsService.XFYUN,
                service.validateVoice(WorkbenchMediaOptionsService.XFYUN));
        Project project = new Project();
        project.setVoiceProvider(WorkbenchMediaOptionsService.XFYUN);
        assertEquals(WorkbenchMediaOptionsService.XFYUN, service.voiceForProject(project));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> voices = (List<Map<String, Object>>) service.options().get("voiceProviders");
        assertTrue((Boolean) voices.get(1).get("available"));
    }
}
