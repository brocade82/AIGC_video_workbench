package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkbenchMusicUpdateServiceTest {
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final StoryboardRepository shots = mock(StoryboardRepository.class);
    private final JobRepository jobs = mock(JobRepository.class);
    private final WorkbenchMusicService music = mock(WorkbenchMusicService.class);
    private final WorkbenchProjectService projectService = mock(WorkbenchProjectService.class);
    private final WorkbenchMediaOptionsService options = mock(WorkbenchMediaOptionsService.class);
    private final VideoService video = mock(VideoService.class);
    private final WorkbenchMusicUpdateService runner = new WorkbenchMusicUpdateService(projects, shots, jobs, music, projectService, options, video);
    private final Project project = new Project();
    private final Storyboard shot = new Storyboard();
    private final Job job = new Job();

    @BeforeEach void setup() {
        project.setId(8L); project.setVideoProvider("comfyui-cloud-new");
        shot.setVideoPath("old-scene.mp4"); shot.setVoicePath("old-voice.wav"); shot.setImagePath("old-image.jpg");
        job.setId(12L); job.setJobType("WORKBENCH_MUSIC_UPDATE");
        when(projects.findById(8L)).thenReturn(Optional.of(project));
        when(jobs.findById(12L)).thenReturn(Optional.of(job));
        when(shots.findByProjectIdOrderBySceneNo(8L)).thenReturn(List.of(shot));
        when(options.isGeneratedVideo("comfyui-cloud-new")).thenReturn(true);
    }

    @Test void reusesExistingPictureVoiceAndVideoAndHandsSameJobToComposer() throws Exception {
        runner.update(8L, 12L, "funmusic", "轻柔古筝");
        verify(projectService).requireExistingMedia(8L, true);
        verify(music).replace(project, List.of(shot), Path.of("data", "projects", "p8"), "funmusic", "轻柔古筝", job.getId());
        verify(video).render(8L, 12L);
        assertEquals("old-scene.mp4", shot.getVideoPath()); assertEquals("old-voice.wav", shot.getVoicePath());
        assertEquals("old-image.jpg", shot.getImagePath()); assertEquals("COMPOSE", job.getScenePhase());
        assertEquals(80, job.getProgress()); assertEquals("RUNNING", job.getStatus());
    }

    @Test void musicFailureDoesNotDispatchComposition() throws Exception {
        doThrow(new IOException("测试平台生成失败")).when(music).replace(any(), anyList(), any(), anyString(), anyString(), any());
        runner.update(8L, 12L, "videodb-music", "水声");
        verifyNoInteractions(video); assertEquals("FAILED", job.getStatus());
        assertTrue(job.getErrorMessage().contains("测试平台生成失败"));
        assertEquals("old-scene.mp4", shot.getVideoPath()); assertEquals("old-voice.wav", shot.getVoicePath());
    }

    @Test void missingVideoBlocksMusicCallEvenIfFileDisappearsAfterSubmission() {
        doThrow(new IllegalArgumentException("缺少视频")).when(projectService).requireExistingMedia(8L, true);
        runner.update(8L, 12L, "funmusic", "古筝");
        verifyNoInteractions(music, video); assertEquals("FAILED", job.getStatus());
    }
}
