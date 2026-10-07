package com.example.travelvideo;

import com.example.travelvideo.controller.WorkbenchController;
import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("demo")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:musicmix;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "workbench.images.enabled=false", "workbench.asset-vector.enabled=false",
        "file.storage.base-dir=./target/content-save-persistence"
})
class MusicMixSettingsPersistenceTest {
    @Autowired WorkbenchController controller;
    @Autowired ProjectRepository projects;
    @Autowired JobRepository jobs;
    @Autowired com.example.travelvideo.repository.StoryboardRepository shots;
    @Autowired com.example.travelvideo.service.WorkbenchProjectService contentService;
    @Autowired com.example.travelvideo.service.GenerationArchiveService archive;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.example.travelvideo.provider.WenlvAIProvider stage2;

    @Test void generatedContentAndTimesSurviveReloadAndShotEditsDoNotOverwriteFullCopy() throws Exception {
        Project p = existingProject(); p.setCity("杭州"); p.setTheme("自然风光"); p.setVideoStyle("唯美抒情");
        p.setDescription("已确认的完整文案/shot/第二段"); projects.saveAndFlush(p);
        controller.saveContent(p.getId(), new WorkbenchController.ContentRequest(p.getTitle(),
                java.util.Map.of("core_angle","", "emotional_tone","", "key_elements",java.util.List.of(),
                        "narrative_rhythm","", "style_notes",""), p.getDescription(), "自然光与湖面"));
        assertEquals(java.util.Map.of(),controller.projectDetail(p.getId()).get("contentPlan"));
        var copy = new com.example.travelvideo.dto.GenerateResponseDto(); copy.setGenerationMode("copywriting");
        copy.setTitle("湖畔慢游"); copy.setCopywriting("模型生成的完整文案/shot/另一段");
        copy.setContentPlan(new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"core_angle\":\"城市慢游\",\"key_elements\":[\"湖面\"]}"));
        org.mockito.Mockito.when(stage2.generateFullStoryboard(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq("zh"),org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.eq("copywriting"))).thenReturn(copy);
        var copyDetail = controller.generateCopywriting(p.getId());
        var generated = projects.findById(p.getId()).orElseThrow();
        assertEquals(copy.getCopywriting(),generated.getDescription()); assertNotNull(generated.getContentGeneratedAt());
        assertEquals(generated.getContentGeneratedAt(),copyDetail.get("contentGeneratedAt"));
        String copyRecord = generated.getContentArchiveId(); assertNotNull(copyRecord);
        controller.saveContent(p.getId(),new WorkbenchController.ContentRequest(generated.getTitle(),
                java.util.Map.of("core_angle","城市慢游","key_elements",java.util.List.of("湖面")),
                "用户最终文案/shot/用户最终第二段","自然光与湖面"));
        var scheme = new com.example.travelvideo.dto.GenerateResponseDto(); scheme.setGenerationMode("storyboard");
        scheme.setTitle(generated.getTitle()); scheme.setCopywriting("不可覆盖的响应文案");
        scheme.setContentPlan(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode());
        var remote = new com.example.travelvideo.dto.GenerateResponseDto.StoryboardShotDto(); remote.setShotId(1);
        remote.setDurationSeconds(15.0); remote.setVisualDescription("湖畔自然光"); remote.setNarration("湖畔慢游");
        scheme.setStoryboard(java.util.List.of(remote));
        org.mockito.Mockito.when(stage2.generateFullStoryboard(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq("zh"),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.eq("用户最终文案/shot/用户最终第二段"),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.eq("storyboard"))).thenReturn(scheme);
        var schemeDetail = controller.generateFromSavedContent(p.getId());
        var current = projects.findById(p.getId()).orElseThrow();
        assertEquals("用户最终文案/shot/用户最终第二段",current.getDescription());
        assertFalse(current.getContentNeedsStoryboard()); assertNotNull(current.getStoryboardGeneratedAt());
        assertEquals(generated.getContentGeneratedAt(),current.getContentGeneratedAt());
        assertEquals(current.getStoryboardGeneratedAt(),schemeDetail.get("storyboardGeneratedAt"));
        assertEquals("城市慢游",((java.util.Map<?,?>)schemeDetail.get("contentPlan")).get("core_angle"));
        assertNotEquals(copyRecord,current.getStage2ArchiveId());
        assertEquals(2,archive.list(p.getId(),null,"STAGE2",false).size());
        assertEquals("COMPLETED",archive.read(p.getId(),copyRecord).get("status"));
        var scene = shots.findByProjectIdOrderBySceneNo(p.getId()).get(0);
        contentService.saveShots(p.getId(),java.util.List.of(java.util.Map.of("id",scene.getId(),"sceneNo",1,
                "copywriting","整套保存的镜头文案","narration","新台词","visualPrompt","湖面","duration",15)));
        var patch = new com.example.travelvideo.entity.Storyboard(); patch.setCopywriting("再次编辑单镜头文案");
        contentService.updateStoryboard(scene.getId(),patch);
        var after = projects.findById(p.getId()).orElseThrow();
        assertEquals("用户最终文案/shot/用户最终第二段",after.getDescription());
        assertEquals(current.getContentSavedAt(),after.getContentSavedAt());
        assertEquals(current.getStoryboardGeneratedAt(),after.getStoryboardGeneratedAt());
        assertEquals("再次编辑单镜头文案",shots.findById(scene.getId()).orElseThrow().getCopywriting());
    }

    @Test void contentAndVideoSettingsPersistWithoutReplacingMedia() {
        Project project = existingProject(); project.setVideoProvider("comfyui-cloud-new");
        project.setStage2ArchiveId("original-scheme"); projects.saveAndFlush(project);
        var shot = new com.example.travelvideo.entity.Storyboard(); shot.setProject(project); shot.setSceneNo(1);
        shot.setVisualPrompt("old visual"); shot.setVideoPath("existing-clip.mp4"); shot.setVideoFingerprint("old-fingerprint"); shots.saveAndFlush(shot);
        controller.saveContent(project.getId(), new WorkbenchController.ContentRequest("城市新标题",
                java.util.Map.of("core_angle","家庭慢游","key_elements",java.util.List.of("湖光")), "修改后的完整文案", "黄昏逆光"));
        var reloaded = projects.findById(project.getId()).orElseThrow();
        assertEquals("修改后的完整文案", reloaded.getDescription()); assertTrue(reloaded.getContentNeedsStoryboard());
        assertNotNull(reloaded.getContentSavedAt());
        var contentTime = reloaded.getContentSavedAt();
        assertNull(reloaded.getContentGeneratedAt()); assertNull(reloaded.getStoryboardGeneratedAt());
        assertEquals("original-scheme", reloaded.getStage2ArchiveId());
        assertEquals("old visual", shots.findById(shot.getId()).orElseThrow().getVisualPrompt());
        assertEquals(24, controller.projectDetail(project.getId()).get("videoFps"));
        controller.saveVideoSettings(project.getId(), new WorkbenchController.VideoSettingsRequest(30,28,123L));
        var detail = controller.projectDetail(project.getId());
        assertEquals(contentTime, detail.get("contentSavedAt"));
        assertNull(detail.get("contentGeneratedAt")); assertNull(detail.get("storyboardGeneratedAt"));
        assertEquals(30, detail.get("videoFps")); assertEquals(28, detail.get("videoSteps")); assertEquals(123L, detail.get("videoSeed"));
        var savedShot = shots.findById(shot.getId()).orElseThrow();
        assertEquals("existing-clip.mp4", savedShot.getVideoPath()); assertEquals("settings-outdated", savedShot.getVideoFingerprint());
        assertTrue(projects.findById(project.getId()).orElseThrow().getRenderOutdated());
        assertTrue(jobs.findByProjectIdOrderByIdDesc(project.getId()).isEmpty());
    }

    @Test void planningSurvivesDatabaseReloadAndOldProjectsKeepAnEmptyPlan() {
        Project old = existingProject();
        assertNull(controller.projectDetail(old.getId()).get("contentSavedAt"));
        assertNull(controller.projectDetail(old.getId()).get("storyboardGeneratedAt"));
        assertEquals(java.util.Map.of(), controller.projectDetail(old.getId()).get("contentPlan"));
        old.setContentPlanJson("{\"core_angle\":\"城市慢游\",\"key_elements\":[\"水乡\"]}");
        old.setStage2ArchiveId("123-stage2-record");
        projects.saveAndFlush(old);
        var detail = controller.projectDetail(old.getId());
        assertEquals("城市慢游", ((java.util.Map<?, ?>) detail.get("contentPlan")).get("core_angle"));
        assertEquals("123-stage2-record", detail.get("stage2ArchiveId"));
    }

    @Test
    void savesMixAcrossReloadWithoutChangingGeneratedMusicAndMarksVideoOutdated() {
        Project project = existingProject();
        var old = controller.projectDetail(project.getId());
        assertEquals(50, old.get("musicVolumePercent"));
        assertEquals(true, old.get("musicDuckingEnabled"));

        var returned = controller.updateMusicMix(project.getId(), new WorkbenchController.MusicMixRequest(150, false));
        Project reloaded = projects.findById(project.getId()).orElseThrow();
        assertEquals(150, reloaded.getMusicVolumePercent());
        assertEquals(false, reloaded.getMusicDuckingEnabled());
        assertEquals("existing-ali-track.wav", reloaded.getMusicPath());
        assertEquals("existing-fingerprint", reloaded.getMusicFingerprint());
        assertEquals("古筝", reloaded.getMusicPrompt());
        assertTrue(reloaded.getResultVideoReady());
        assertTrue(reloaded.getRenderOutdated());
        assertEquals(150, returned.get("musicVolumePercent"));
        assertEquals(false, returned.get("musicDuckingEnabled"));
        assertTrue(jobs.findByProjectIdOrderByIdDesc(project.getId()).isEmpty());

        reloaded.setRenderOutdated(false);
        projects.saveAndFlush(reloaded);
        controller.updateMusicMix(project.getId(), new WorkbenchController.MusicMixRequest(150, false));
        assertFalse(projects.findById(project.getId()).orElseThrow().getRenderOutdated());
    }

    @Test
    void rejectsInvalidSettingsAndEditsDuringAnActiveRender() {
        Project project = existingProject();
        for (Integer value : new Integer[]{-1, 201, null}) {
            assertThrows(IllegalArgumentException.class, () -> controller.updateMusicMix(
                    project.getId(), new WorkbenchController.MusicMixRequest(value, true)));
        }
        assertThrows(IllegalArgumentException.class, () -> controller.updateMusicMix(
                project.getId(), new WorkbenchController.MusicMixRequest(100, null)));
        assertNull(projects.findById(project.getId()).orElseThrow().getMusicVolumePercent());
        Job job = new Job();
        job.setProjectId(project.getId()); job.setStatus("RUNNING"); job.setJobType("WORKBENCH_VIDEO_RENDER");
        jobs.saveAndFlush(job);
        var error = assertThrows(ResponseStatusException.class, () -> controller.updateMusicMix(
                project.getId(), new WorkbenchController.MusicMixRequest(100, true)));
        assertEquals(409, error.getStatusCode().value());
        assertNull(projects.findById(project.getId()).orElseThrow().getMusicVolumePercent());
        job.setStatus("COMPLETED"); jobs.saveAndFlush(job);
        controller.updateMusicMix(project.getId(), new WorkbenchController.MusicMixRequest(0, false));
        assertEquals(0, projects.findById(project.getId()).orElseThrow().getMusicVolumePercent());
        controller.updateMusicMix(project.getId(), new WorkbenchController.MusicMixRequest(200, false));
        assertEquals(200, projects.findById(project.getId()).orElseThrow().getMusicVolumePercent());
    }

    private Project existingProject() {
        Project project = new Project();
        project.setTitle("配乐音量持久化测试"); project.setDuration("15s");
        project.setMusicProvider("funmusic"); project.setMusicPrompt("古筝");
        project.setMusicPath("existing-ali-track.wav"); project.setMusicFingerprint("existing-fingerprint");
        project.setResultVideoReady(true); project.setResultVideoPath("existing-final.mp4");
        return projects.saveAndFlush(project);
    }
}
