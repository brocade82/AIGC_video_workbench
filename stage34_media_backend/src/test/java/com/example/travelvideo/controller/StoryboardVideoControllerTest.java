package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StoryboardVideoControllerTest {
    private WorkbenchController controller;
    private JobRepository jobs;
    private WorkbenchProjectService projects;
    private WorkbenchMediaOptionsService options;
    private RealMediaGenerationService media;
    private WorkbenchMediaGenerationService local;
    private VideoService render;
    private Project project;

    @BeforeEach
    void prepare() {
        ProjectRepository repository = mock(ProjectRepository.class);
        jobs = mock(JobRepository.class); projects = mock(WorkbenchProjectService.class);
        options = mock(WorkbenchMediaOptionsService.class); media = mock(RealMediaGenerationService.class);
        local = mock(WorkbenchMediaGenerationService.class); render = mock(VideoService.class);
        project = new Project(); project.setId(7L);
        Storyboard shot = new Storyboard(); shot.setId(12L); shot.setProject(project); shot.setSceneNo(2);
        when(projects.requireStoryboard(12L)).thenReturn(shot);
        when(repository.findById(7L)).thenReturn(Optional.of(project));
        when(projects.storyboardCount(7L)).thenReturn(3);
        when(options.videoForProject(project)).thenReturn("comfyui-cloud-new");
        when(options.isGeneratedVideo("comfyui-cloud-new")).thenReturn(true);
        when(jobs.saveAndFlush(any())).thenAnswer(invocation -> {
            Job job = invocation.getArgument(0); job.setId(41L); return job;
        });
        controller = new WorkbenchController(repository, jobs, projects, local, render,
                mock(RagAssetLibraryService.class), mock(FfmpegLocatorService.class), mock(WenlvAIProvider.class),
                media, options, mock(WorkbenchMusicService.class), mock(AssetCatalogService.class), mock(SafetyService.class));
    }

    @Test
    void queuesPersistedTargetJobBeforeDispatchWithoutStage2OrFullGeneration() {
        Job result = controller.generateStoryboardVideo(12L);
        assertEquals("WORKBENCH_SCENE_MEDIA", result.getJobType()); assertEquals(12L, result.getStoryboardId());
        assertEquals(7L, result.getProjectId()); assertEquals(2, result.getCurrentScene());
        assertEquals(3, result.getTotalScenes()); assertEquals("QUEUED", result.getStatus());
        var order = inOrder(projects, jobs, media);
        order.verify(projects).requireIdleProject(7L);
        order.verify(jobs).saveAndFlush(result);
        order.verify(media).generateStoryboardMedia(7L, 12L, 41L, "comfyui-cloud-new");
        verify(media, never()).generateFullMedia(anyLong(), anyLong(), anyString());
        verify(projects, never()).regenerateStoryboard(anyLong());
        verifyNoInteractions(local, render);
    }

    @Test
    void existingActiveJobRejectsSubmissionBeforeQueueing() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "项目正在处理"))
                .when(projects).requireIdleProject(7L);
        var error = assertThrows(ResponseStatusException.class, () -> controller.generateStoryboardVideo(12L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(jobs, never()).saveAndFlush(any()); verifyNoInteractions(media, local, render);
    }

    @Test
    void localImageCompositionRejectsModelGenerationWithActionableMessage() {
        when(options.videoForProject(project)).thenReturn("local");
        var error = assertThrows(ResponseStatusException.class, () -> controller.generateStoryboardVideo(12L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode()); assertTrue(error.getReason().contains("更新成片"));
        verify(jobs, never()).saveAndFlush(any()); verifyNoInteractions(media, local, render);
    }
}
