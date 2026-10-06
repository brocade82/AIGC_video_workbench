package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.ComfyUiImageToVideoProvider;
import com.example.travelvideo.provider.MiniMaxImageToVideoProvider;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 仅模拟 TTS、视频提供方和数据库，检查耗时调用之前已经保存真实分镜位置。 */
class MediaJobProgressTest {
    private record Progress(Integer scene, Integer total, String phase, Integer percent) {}

    @Test void savesSceneBeforeEachApiCallAndKeepsProgressMonotonic() throws Exception {
        verifyFlow(false, false);
    }

    @Test void failureKeepsTheExactSceneAndDoesNotStartComposition() throws Exception {
        verifyFlow(true, false);
    }

    @Test void reusedVideosStillReportScenesWithoutCallingVideoApi() throws Exception {
        verifyFlow(false, true);
    }

    private void verifyFlow(boolean failSecond, boolean reuse) throws Exception {
        Files.createDirectories(Path.of("target"));
        Path root = Files.createTempDirectory(Path.of("target"), "job-progress-").toAbsolutePath();
        var picture = new BufferedImage(180, 120, BufferedImage.TYPE_INT_RGB);
        var random = new Random(42);
        for (int y = 0; y < picture.getHeight(); y++)
            for (int x = 0; x < picture.getWidth(); x++) picture.setRGB(x, y, random.nextInt());
        Path source = root.resolve("source.png"); ImageIO.write(picture, "png", source.toFile());
        Path existingVideo = root.resolve("existing.mp4"); Files.write(existingVideo, new byte[12000]);

        var jobs = mock(JobRepository.class);
        var projects = mock(ProjectRepository.class);
        var shots = mock(StoryboardRepository.class);
        var miniMax = mock(MiniMaxImageToVideoProvider.class);
        var comfy = mock(ComfyUiImageToVideoProvider.class);
        var voice = mock(WorkbenchVoiceService.class);
        var video = mock(VideoService.class);
        var music = mock(WorkbenchMusicService.class);
        var validation = mock(FileValidationService.class);
        var project = new Project();
        project.setId(-1 - Math.floorMod(System.nanoTime(), 1_000_000_000L));
        project.setTitle("离线进度测试");
        var job = new Job(); job.setId(1L); job.setJobType("WORKBENCH_MEDIA");
        var scenes = new ArrayList<Storyboard>();
        for (int n = 1; n <= 2; n++) {
            var scene = new Storyboard(); scene.setProject(project); scene.setSceneNo(n);
            scene.setImageSourcePath(source.toString()); scene.setImageUserSelected(true);
            scene.setNarration("旁白 " + n); scene.setDuration(4);
            if (reuse) scene.setVideoPath(existingVideo.toString());
            scenes.add(scene);
        }
        when(jobs.findById(1L)).thenReturn(Optional.of(job));
        when(projects.findById(project.getId())).thenReturn(Optional.of(project));
        when(shots.findByProjectIdOrderBySceneNo(project.getId())).thenReturn(scenes);
        var saved = new ArrayList<Progress>();
        when(jobs.save(any(Job.class))).thenAnswer(call -> {
            Job value = call.getArgument(0);
            saved.add(new Progress(value.getCurrentScene(), value.getTotalScenes(), value.getScenePhase(), value.getProgress()));
            return value;
        });
        when(comfy.dimensionsFor(any(VideoOutputSettings.class), eq(true))).thenReturn(new ComfyUiImageToVideoProvider.Dimensions(128, 64));
        when(voice.label(project)).thenReturn("模拟配音");
        when(voice.generatedPath(eq(project), any(Path.class), anyInt()))
                .thenAnswer(call -> root.resolve("voice_" + call.getArgument(2) + ".wav"));
        when(voice.generateVoice(eq(project), anyString(), anyString(), anyString(), anyDouble()))
                .thenAnswer(call -> {
                    Progress progress = saved.get(saved.size() - 1);
                    assertEquals("VOICE", progress.phase()); assertEquals(2, progress.total());
                    assertEquals("旁白 " + progress.scene(), call.getArgument(1));
                    Files.write(Path.of(call.getArgument(3, String.class)), new byte[2000]);
                    return call.getArgument(3);
                });
        if (!reuse) {
            when(comfy.generateNew(any(Path.class), anyString(), anyInt(), any(Path.class), any(VideoOutputSettings.class)))
                    .thenAnswer(call -> {
                        Progress progress = saved.get(saved.size() - 1);
                        assertEquals("VIDEO", progress.phase()); assertEquals(2, progress.total());
                        assertEquals(job.getCurrentScene(), progress.scene());
                        if (failSecond && progress.scene() == 2) throw new java.io.IOException("第二个分镜模拟失败");
                        Path output = call.getArgument(3); Files.write(output, new byte[12000]);
                        return output.toString();
                    });
        }
        var locator = mock(FfmpegLocatorService.class);
        var probe = mock(FfmpegMediaProbeService.class);
        when(locator.findFfmpeg()).thenReturn("ffmpeg");
        when(probe.probe(eq("ffmpeg"), any(Path.class)))
                .thenReturn(new FfmpegMediaProbeService.MediaInfo(5, true, true, 1280, 720));
        var service = new RealMediaGenerationService(miniMax, comfy, voice,
                mock(RagAssetLibraryService.class), mock(AssetCatalogService.class), validation,
                video, jobs, projects, shots, music, locator, probe, mock(NarrationPreflightService.class));
        service.generateFullMedia(project.getId(), 1L, WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW);

        verifyNoInteractions(miniMax);
        int lastVoice = -1, firstVideo = saved.size();
        for (int n = 0; n < saved.size(); n++) {
            if ("VOICE".equals(saved.get(n).phase())) lastVoice = n;
            if ("VIDEO".equals(saved.get(n).phase())) firstVideo = Math.min(firstVideo, n);
        }
        assertTrue(lastVoice < firstVideo, "先准备完整配音并检查总长，再调用视频平台");
        assertTrue(saved.stream().anyMatch(value -> "TIMING".equals(value.phase())));
        for (int n = 1; n < saved.size(); n++)
            assertTrue(saved.get(n).percent() >= saved.get(n - 1).percent(), "Percent cannot go backwards");
        if (failSecond) {
            assertEquals("FAILED", job.getStatus()); assertEquals(2, job.getCurrentScene());
            assertEquals("VIDEO", job.getScenePhase());
            verify(video, never()).render(anyLong(), anyLong());
        } else {
            assertTrue(saved.stream().anyMatch(value -> Integer.valueOf(2).equals(value.scene())
                    && "SCENE_READY".equals(value.phase())));
            assertNull(job.getCurrentScene()); assertEquals(2, job.getTotalScenes());
            verify(video).render(project.getId(), 1L);
        }
        if (reuse) verify(comfy, never()).generateNew(any(), anyString(), anyInt(), any(), any(VideoOutputSettings.class));
    }
}
