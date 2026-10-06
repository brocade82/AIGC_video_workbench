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
        "workbench.images.enabled=false", "workbench.asset-vector.enabled=false"
})
class MusicMixSettingsPersistenceTest {
    @Autowired WorkbenchController controller;
    @Autowired ProjectRepository projects;
    @Autowired JobRepository jobs;
    @Autowired com.example.travelvideo.repository.StoryboardRepository shots;

    @Test void contentAndVideoSettingsPersistWithoutReplacingMedia() {
        Project project = existingProject(); project.setVideoProvider("comfyui-cloud-new");
        project.setStage2ArchiveId("original-scheme"); projects.saveAndFlush(project);
        var shot = new com.example.travelvideo.entity.Storyboard(); shot.setProject(project); shot.setSceneNo(1);
        shot.setVisualPrompt("old visual"); shot.setVideoPath("existing-clip.mp4"); shot.setVideoFingerprint("old-fingerprint"); shots.saveAndFlush(shot);
        controller.saveContent(project.getId(), new WorkbenchController.ContentRequest("城市新标题",
                java.util.Map.of("core_angle","家庭慢游","key_elements",java.util.List.of("湖光")), "修改后的完整文案", "黄昏逆光"));
        var reloaded = projects.findById(project.getId()).orElseThrow();
        assertEquals("修改后的完整文案", reloaded.getDescription()); assertTrue(reloaded.getContentNeedsStoryboard());
        assertEquals("original-scheme", reloaded.getStage2ArchiveId());
        assertEquals("old visual", shots.findById(shot.getId()).orElseThrow().getVisualPrompt());
        assertEquals(24, controller.projectDetail(project.getId()).get("videoFps"));
        controller.saveVideoSettings(project.getId(), new WorkbenchController.VideoSettingsRequest(30,28,123L));
        var detail = controller.projectDetail(project.getId());
        assertEquals(30, detail.get("videoFps")); assertEquals(28, detail.get("videoSteps")); assertEquals(123L, detail.get("videoSeed"));
        var savedShot = shots.findById(shot.getId()).orElseThrow();
        assertEquals("existing-clip.mp4", savedShot.getVideoPath()); assertEquals("settings-outdated", savedShot.getVideoFingerprint());
        assertTrue(projects.findById(project.getId()).orElseThrow().getRenderOutdated());
        assertTrue(jobs.findByProjectIdOrderByIdDesc(project.getId()).isEmpty());
    }

    @Test void planningSurvivesDatabaseReloadAndOldProjectsKeepAnEmptyPlan() {
        Project old = existingProject();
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
