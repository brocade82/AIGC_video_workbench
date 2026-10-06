package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VideoNarrationTimingRenderTest {
    @TempDir Path root;

    @ParameterizedTest
    @CsvSource({"2.86,2.274,15.0,EXTENDED", "10.6,10.0,15.0,EXTENDED"})
    void completeRenderSavesActualTimingAndPreservesOriginalStageTwoPlan(
            double voiceSeconds, double speechEnd, double rendered, String adjustment) throws Exception {
        Fixture f = fixture(voiceSeconds, speechEnd, rendered);
        f.service.render(901L, 902L);
        assertEquals("COMPLETED", f.job.getStatus());
        assertEquals(6, f.scene.getDuration()); assertEquals("00:06", f.scene.getEndTime());
        assertEquals("15s", f.project.getDuration());
        assertEquals(rendered, f.scene.getRenderedDurationSeconds());
        assertEquals(speechEnd, f.scene.getVoiceSpeechEndSeconds());
        assertEquals(adjustment, f.scene.getTimingAdjustment());
        verify(f.storyboards).saveAll(List.of(f.scene));
        verify(f.safeOutput).promote(root.resolve("staging.mp4"), root.resolve("final.mp4"));
    }

    @Test
    void validationFailureKeepsPreviousRenderTimingAndFinalPath() throws Exception {
        Fixture f = fixture(2.86, 2.274, 15.0);
        f.scene.setRenderedDurationSeconds(6.0); f.project.setResultVideoPath("previous-final.mp4");
        doThrow(new IOException("invalid final video")).when(f.service)
                .validateOutputVideo(anyString(), anyString(), anyDouble(), any());
        f.service.render(901L, 902L);
        assertEquals("FAILED", f.job.getStatus());
        assertEquals(6, f.scene.getDuration()); assertEquals(6.0, f.scene.getRenderedDurationSeconds());
        assertEquals("previous-final.mp4", f.project.getResultVideoPath());
        verify(f.safeOutput, never()).promote(any(), any());
        verify(f.storyboards, never()).saveAll(any());
    }

    @Test
    void rejectsCompositionThatDoesNotMatchRequestedDurationBeforePromotion() throws Exception {
        Fixture f = fixture(2.86, 2.274, 13.0);
        f.project.setResultVideoPath("previous-final.mp4");
        f.service.render(901L, 902L);
        assertEquals("FAILED", f.job.getStatus());
        assertTrue(f.job.getErrorMessage().contains("没有达到项目目标时长"));
        assertEquals("previous-final.mp4", f.project.getResultVideoPath());
        verify(f.safeOutput, never()).promote(any(), any());
    }

    private Fixture fixture(double voiceSeconds, double speechEnd, double rendered) throws Exception {
        var storyboards = mock(StoryboardRepository.class); var jobs = mock(JobRepository.class);
        var projects = mock(ProjectRepository.class); var locator = mock(FfmpegLocatorService.class);
        var probe = mock(FfmpegMediaProbeService.class); var safe = mock(SafeMediaOutputService.class);
        var watermark = mock(CopyrightWatermarkService.class);
        var timing = spy(new NarrationTimingService(new FfmpegProcessRunner()));
        var service = spy(new VideoService(storyboards, jobs, projects, locator, probe,
                new VideoTransitionPlanner(), new VideoMotionTailPlanner(), new SubtitleTimelineService(),
                safe, new FfmpegProcessRunner(), watermark, timing));
        Path image = root.resolve("image.png"), voice = root.resolve("voice.wav"), source = root.resolve("source.mp4");
        Files.write(image, new byte[2048]); Files.write(voice, new byte[2048]); Files.write(source, new byte[11000]);
        var scene = new Storyboard(); scene.setSceneNo(1); scene.setDuration(6); scene.setShotType("正片");
        scene.setStartTime("00:00"); scene.setEndTime("00:06"); scene.setImagePath(image.toString());
        scene.setVoicePath(voice.toString()); scene.setVideoPath(source.toString());
        var project = new Project(); project.setId(901L); project.setDuration("15s");
        project.setMusicProvider("none");
        var job = new Job(); job.setId(902L); job.setJobType("VIDEO_RENDER");
        when(storyboards.findByProjectIdOrderBySceneNo(901L)).thenReturn(List.of(scene));
        when(projects.findById(901L)).thenReturn(Optional.of(project));
        when(jobs.findById(902L)).thenReturn(Optional.of(job));
        when(locator.findFfmpeg()).thenReturn("ffmpeg");
        when(probe.probe("ffmpeg", source)).thenReturn(new FfmpegMediaProbeService.MediaInfo(6, true, true));
        when(probe.probe("ffmpeg", voice)).thenReturn(new FfmpegMediaProbeService.MediaInfo(voiceSeconds, false, true));
        doReturn(new NarrationTimingService.VoiceTiming(voiceSeconds, speechEnd, true))
                .when(timing).inspect("ffmpeg", voice, voiceSeconds);
        doReturn(root.toString()).when(service).outputDirectory(901L);
        doNothing().when(service).createSceneVideo(any(), anyString(), anyString(),
                any(NarrationTimingService.SceneTiming.class), anyDouble(), anyBoolean(), any());
        doReturn(rendered).when(service).composeTimeline(any(), anyList(), anyList(), anyList(),
                anyString(), anyString(), any());
        doNothing().when(service).validateOutputVideo(anyString(), anyString(), anyDouble(), any());
        when(safe.stagingPath(root.resolve("final.mp4"), 902L)).thenReturn(root.resolve("staging.mp4"));
        when(watermark.buildPayload(anyLong(), anyInt(), any(), any())).thenReturn("payload");
        when(watermark.digest(anyString())).thenReturn("digest");
        return new Fixture(service, storyboards, safe, scene, project, job);
    }

    private record Fixture(VideoService service, StoryboardRepository storyboards, SafeMediaOutputService safeOutput,
                           Storyboard scene, Project project, Job job) { }
}
