package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.ComfyUiImageToVideoProvider;
import com.example.travelvideo.provider.MiniMaxImageToVideoProvider;
import com.example.travelvideo.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 验证首帧、任务范围和缓存；视频/TTS 提供方全部模拟，不发出外部请求。 */
class SingleStoryboardVideoGenerationTest {
    private Path root, output;
    private Project project;
    private List<Storyboard> scenes;
    private Job job;
    private JobRepository jobs;
    private ProjectRepository projects;
    private StoryboardRepository shots;
    private MiniMaxImageToVideoProvider minimax;
    private ComfyUiImageToVideoProvider comfy;
    private WorkbenchVoiceService voice;
    private RagAssetLibraryService rag;
    private WorkbenchMusicService music;
    private VideoService render;
    private FfmpegMediaProbeService probe;
    private ComfyUiImageToVideoProvider.Dimensions frameSize = new ComfyUiImageToVideoProvider.Dimensions(320, 192);
    private RealMediaGenerationService service;
    private NarrationPreflightService preflight;
    private final AtomicInteger generationCount = new AtomicInteger();

    @BeforeEach
    void prepare() throws Exception {
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "single-scene-");
        project = new Project(); project.setId(-Math.abs(System.nanoTime()));
        project.setTitle("本地测试"); project.setCity("杭州"); project.setStatus("COMPLETED");
        project.setResultVideoReady(true); project.setResultVideoPath("existing-final.mp4");
        project.setRenderOutdated(false); project.setVideoProvider("comfyui-cloud-new");
        project.setVoiceProvider("edge"); project.setVoiceLanguage("zh"); project.setMusicProvider("none");
        project.setAspectRatio("16:9"); project.setFitMode("cover");
        output = Path.of("data/projects/p" + project.getId()).toAbsolutePath().normalize();
        assertFalse(Files.exists(output), "测试输出目录必须尚不存在");
        scenes = List.of(scene(11L, 1), scene(12L, 2), scene(13L, 3));
        job = new Job(); job.setId(41L); job.setProjectId(project.getId());
        job.setStoryboardId(12L); job.setJobType("WORKBENCH_SCENE_MEDIA"); job.setStatus("QUEUED");
        jobs = mock(JobRepository.class); projects = mock(ProjectRepository.class);
        shots = mock(StoryboardRepository.class); minimax = mock(MiniMaxImageToVideoProvider.class);
        comfy = mock(ComfyUiImageToVideoProvider.class); voice = mock(WorkbenchVoiceService.class);
        rag = mock(RagAssetLibraryService.class); music = mock(WorkbenchMusicService.class);
        render = mock(VideoService.class);
        probe = mock(FfmpegMediaProbeService.class);
        var locator = mock(FfmpegLocatorService.class);
        when(locator.findFfmpeg()).thenReturn("ffmpeg");
        when(probe.probe(eq("ffmpeg"), any(Path.class))).thenAnswer(invocation -> {
            var settings = VideoOutputSettings.from(project);
            return new FfmpegMediaProbeService.MediaInfo(5, true, true, settings.width(), settings.height());
        });
        when(jobs.findById(41L)).thenReturn(Optional.of(job));
        when(projects.findById(project.getId())).thenReturn(Optional.of(project));
        when(shots.findByProjectIdOrderBySceneNo(project.getId())).thenReturn(scenes);
        when(voice.label(project)).thenReturn("Edge TTS");
        when(voice.generatedPath(eq(project), any(Path.class), anyInt())).thenAnswer(invocation ->
                ((Path) invocation.getArgument(1)).resolve("scene_" + invocation.getArgument(2) + "_edge_voice.wav"));
        when(comfy.dimensionsFor(any(VideoOutputSettings.class), eq(true))).thenAnswer(invocation -> frameSize);
        when(comfy.generateNew(any(), anyString(), anyInt(), any(), any(VideoOutputSettings.class))).thenAnswer(invocation -> {
            // 图生视频必须使用目标镜头保存的红色图片，并将该镜头提示词传给平台。
            BufferedImage frame = ImageIO.read(((Path) invocation.getArgument(0)).toFile());
            assertEquals(frameSize.width(), frame.getWidth()); assertEquals(frameSize.height(), frame.getHeight());
            int center = frame.getRGB(frame.getWidth() / 2, frame.getHeight() / 2);
            String prompt = invocation.getArgument(1);
            assertTrue(prompt.contains("镜头"));
            if (prompt.contains("镜头2")) assertTrue(((center >> 16) & 255) > ((center >> 8) & 255) + 80);
            else assertTrue(((center >> 8) & 255) > ((center >> 16) & 255) + 80);
            Path destination = invocation.getArgument(3);
            byte[] content = new byte[12 * 1024]; content[0] = (byte) generationCount.incrementAndGet();
            Files.write(destination, content);
            return destination.toString();
        });
        preflight = mock(NarrationPreflightService.class);
        service = new RealMediaGenerationService(minimax, comfy, voice, rag, mock(AssetCatalogService.class),
                new FileValidationService(), render, jobs, projects, shots, music, locator, probe, preflight);
    }

    private Storyboard scene(long id, int number) throws Exception {
        Storyboard scene = new Storyboard(); scene.setId(id); scene.setProject(project);
        scene.setSceneNo(number); scene.setDuration(5); scene.setVisualPrompt("镜头" + number);
        scene.setNarration("本地配音夹具"); scene.setEmotion("温暖"); scene.setCameraMovement("缓慢推进");
        BufferedImage image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 180; y++) for (int x = 0; x < 320; x++) {
            int color = number == 2 ? ((150 + x % 90) << 16) | ((y % 60) << 8) | (x * y % 80)
                    : ((x % 60) << 16) | ((150 + y % 90) << 8) | (x * y % 80);
            image.setRGB(x, y, color);
        }
        Path saved = root.resolve("selected-" + number + ".png"); ImageIO.write(image, "png", saved.toFile());
        assertTrue(Files.size(saved) > 1024);
        scene.setImagePath(saved.toString()); scene.setImageSourcePath(saved.toString());
        scene.setImageUserSelected(true); scene.setImageOrigin("AI"); scene.setSourceAssetKey("asset-" + id);
        scene.setVoicePath(Files.write(root.resolve("voice-" + number + ".wav"), new byte[2048]).toString());
        scene.setVideoPath(Files.write(root.resolve("video-" + number + ".mp4"), new byte[12 * 1024]).toString());
        return scene;
    }

    private void generate() {
        service.generateStoryboardMedia(project.getId(), 12L, 41L, "comfyui-cloud-new");
    }

    @Test
    void oldTitleCardClipsAreRegeneratedWithModelTitlesAndNoFooterThenReused() throws Exception {
        Storyboard opening = scenes.get(0), ending = scenes.get(2);
        opening.setShotType("片头"); ending.setShotType("片尾");
        ending.setVideoFingerprint("pre-clean-background-policy");
        for (Storyboard card : List.of(opening, ending)) {
            card.setVisualPrompt("镜头" + card.getSceneNo() + "的西湖湖面，主标题‘西湖’，品牌标识码，小字版权说明，暖色光线");
            card.setGenerationPrompt("cinematic ending title card, West Lake sunset, text overlay 'West Lake, welcome', brand logo, slow pull back");
            card.setCopywriting("西湖晨光");
        }
        String previousOpening = opening.getVideoPath(), previousEnding = ending.getVideoPath();
        String normal = scenes.get(1).getVideoPath();
        Job fullJob = new Job(); fullJob.setId(42L);
        when(jobs.findById(42L)).thenReturn(Optional.of(fullJob));
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertNotEquals("FAILED", fullJob.getStatus(), fullJob.getErrorMessage());
        assertEquals(2, generationCount.get());
        assertNotEquals(previousOpening, opening.getVideoPath()); assertNotEquals(previousEnding, ending.getVideoPath());
        assertArrayEquals(Files.readAllBytes(Path.of(normal)), Files.readAllBytes(Path.of(scenes.get(1).getVideoPath())),
                "已有正片可以搬入项目目录，但必须继续复用其内容");
        assertTrue(Files.exists(Path.of(previousOpening))); assertTrue(Files.exists(Path.of(previousEnding)));
        var prompts = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(comfy, times(2)).generateNew(any(), prompts.capture(), anyInt(), any(), any(VideoOutputSettings.class));
        for (String prompt : prompts.getAllValues()) {
            assertTrue(prompt.contains("西湖湖面")); assertTrue(prompt.contains("West Lake sunset"));
            assertTrue(prompt.contains("title card")); assertTrue(prompt.contains("text overlay"));
            assertFalse(prompt.contains("brand logo")); assertFalse(prompt.contains("品牌标识码"));
            assertTrue(prompt.contains("西湖晨光")); assertFalse(prompt.contains("No added text"));
            assertTrue(prompt.contains("No footer fine print"));
            assertTrue(prompt.contains("large expressive Chinese brush-calligraphy"));
            assertTrue(prompt.contains("65-85%"));
            assertFalse(prompt.contains("West Lake, welcome"), "主标题须与当前分镜文案一致");
            assertFalse(prompt.contains("主标题‘西湖’"), "中文画面描述也须使用同一主标题");
        }
        String fingerprint = ending.getVideoFingerprint();
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertNotEquals("FAILED", fullJob.getStatus(), fullJob.getErrorMessage());
        assertEquals(2, generationCount.get(), "已按新规则生成的标题卡应继续复用");
        assertEquals(fingerprint, ending.getVideoFingerprint());
    }

    @Test
    void generatesOnlyTargetFromSavedImageAndLeavesFinalAndOtherShotsIntact() throws Exception {
        String first = scenes.get(0).getVideoPath(), third = scenes.get(2).getVideoPath();
        String source = scenes.get(1).getImageSourcePath();
        generate();
        assertEquals("COMPLETED", job.getStatus()); assertEquals(100, job.getProgress());
        assertEquals(2, job.getCurrentScene()); assertEquals(3, job.getTotalScenes());
        assertEquals(scenes.get(1).getVideoPath(), job.getResultPath());
        assertTrue(job.getMessage().contains("更新成片")); assertTrue(project.getRenderOutdated());
        assertEquals("existing-final.mp4", project.getResultVideoPath());
        assertTrue(project.getResultVideoReady()); assertEquals("COMPLETED", project.getStatus());
        assertEquals(source, scenes.get(1).getImageSourcePath()); assertTrue(scenes.get(1).isImageUserSelected());
        assertEquals("AI", scenes.get(1).getImageOrigin()); assertEquals("asset-12", scenes.get(1).getSourceAssetKey());
        assertEquals(first, scenes.get(0).getVideoPath()); assertEquals(third, scenes.get(2).getVideoPath());
        verify(shots, never()).save(scenes.get(0)); verify(shots, never()).save(scenes.get(2));
        verify(voice).requireReady(project, List.of(scenes.get(1)));
        verify(voice, never()).generateVoice(any(), anyString(), anyString(), anyString(), any());
        assertEquals(1, generationCount.get());
        verifyNoInteractions(minimax, rag, music, render);
    }

    @Test
    void explicitRerunDoesNotReuseSameFingerprintOrOverwriteLastGoodClip() throws Exception {
        generate();
        Path previous = Path.of(scenes.get(1).getVideoPath()); byte[] bytes = Files.readAllBytes(previous);
        String fingerprint = scenes.get(1).getVideoFingerprint();
        generate();
        assertEquals("COMPLETED", job.getStatus()); assertEquals(2, generationCount.get());
        assertEquals(fingerprint, scenes.get(1).getVideoFingerprint());
        assertNotEquals(previous.toString(), scenes.get(1).getVideoPath());
        assertArrayEquals(bytes, Files.readAllBytes(previous));
        verifyNoInteractions(minimax, music, render);
    }

    @Test
    void platformFailureKeepsPreviousClipAndOtherShots() throws Exception {
        String previous = scenes.get(1).getVideoPath(); byte[] bytes = Files.readAllBytes(Path.of(previous));
        when(comfy.generateNew(any(), anyString(), anyInt(), any(), any(VideoOutputSettings.class)))
                .thenThrow(new java.io.IOException("模拟平台失败"));
        generate();
        assertEquals("FAILED", job.getStatus()); assertTrue(job.getErrorMessage().contains("模拟平台失败"));
        assertEquals(previous, scenes.get(1).getVideoPath()); assertArrayEquals(bytes, Files.readAllBytes(Path.of(previous)));
        assertEquals("existing-final.mp4", project.getResultVideoPath());
        verify(shots, never()).save(scenes.get(0)); verify(shots, never()).save(scenes.get(2));
        verifyNoInteractions(minimax, music, render);
    }

    @Test
    void fullTimelineVoiceCheckHappensBeforeAnyVideoApiAndKeepsExistingResults() throws Exception {
        var original = scenes.stream().map(Storyboard::getVideoPath).toList();
        var fullJob = new Job(); fullJob.setId(42L);
        when(jobs.findById(42L)).thenReturn(Optional.of(fullJob));
        doThrow(new IllegalArgumentException("实际配音时长检查未通过：第 2 个镜头需要精简台词"))
                .when(preflight).check(project, scenes, true);
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertEquals("FAILED", fullJob.getStatus()); assertEquals("TIMING", fullJob.getScenePhase());
        assertTrue(fullJob.getErrorMessage().contains("第 2 个镜头"));
        assertEquals(original, scenes.stream().map(Storyboard::getVideoPath).toList());
        assertEquals("existing-final.mp4", project.getResultVideoPath());
        verify(comfy, never()).generateNew(any(), anyString(), anyInt(), any(), any(VideoOutputSettings.class));
        verifyNoInteractions(minimax, render, music);
    }

    @Test
    void missingChosenImageFailsWithoutPickingDifferentRagImage() throws Exception {
        Files.delete(Path.of(scenes.get(1).getImageSourcePath()));
        generate();
        assertEquals("FAILED", job.getStatus()); assertTrue(job.getErrorMessage().contains("已选图片缺失"));
        assertEquals(0, generationCount.get());
        verifyNoInteractions(minimax, rag, music, render);
    }

    @Test
    void followingProjectUpdateReusesNewTargetAndOtherValidClipsBeforeComposing() throws Exception {
        generate();
        String fingerprint = scenes.get(1).getVideoFingerprint();
        Job fullJob = new Job(); fullJob.setId(42L); fullJob.setProjectId(project.getId());
        when(jobs.findById(42L)).thenReturn(Optional.of(fullJob));
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertNotEquals("FAILED", fullJob.getStatus(), fullJob.getErrorMessage());
        assertEquals(1, generationCount.get(), "更新成片不得再次调用已完成镜头的生成 API");
        assertEquals(fingerprint, scenes.get(1).getVideoFingerprint());
        verify(render).render(project.getId(), 42L);
        verify(music).prepare(eq(project), eq(scenes), eq(output), eq(42L));
        verifyNoInteractions(minimax, rag);
    }

    @Test
    void twoKSelectionReachesProviderAndResolutionChangeInvalidatesTheOldFingerprint() throws Exception {
        generate();
        String oldFingerprint = scenes.get(1).getVideoFingerprint();
        project.setOutputResolution("2K");
        frameSize = new ComfyUiImageToVideoProvider.Dimensions(2560, 1440);
        Job fullJob = new Job(); fullJob.setId(42L); fullJob.setProjectId(project.getId());
        when(jobs.findById(42L)).thenReturn(Optional.of(fullJob));
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertNotEquals("FAILED", fullJob.getStatus(), fullJob.getErrorMessage());
        assertNotEquals(oldFingerprint, scenes.get(1).getVideoFingerprint());
        assertEquals(2, generationCount.get());
        verify(comfy).generateNew(any(Path.class), contains("镜头2"), eq(5), any(Path.class),
                eq(new VideoOutputSettings("16:9", "2K", "cover")));
        verify(render).render(project.getId(), 42L);
    }

    @Test
    void lowResolutionLegacyClipIsRegeneratedInsteadOfBeingUpscaled() throws Exception {
        project.setOutputResolution("2K");
        Path previous = Path.of(scenes.get(1).getVideoPath());
        byte[] before = Files.readAllBytes(previous);
        when(probe.probe("ffmpeg", previous)).thenReturn(new FfmpegMediaProbeService.MediaInfo(5, true, true, 864, 480));
        Job fullJob = new Job(); fullJob.setId(42L);
        when(jobs.findById(42L)).thenReturn(Optional.of(fullJob));
        service.generateFullMedia(project.getId(), 42L, "comfyui-cloud-new");
        assertNotEquals("FAILED", fullJob.getStatus(), fullJob.getErrorMessage());
        assertEquals(1, generationCount.get());
        assertNotEquals(previous.toString(), scenes.get(1).getVideoPath());
        assertArrayEquals(before, Files.readAllBytes(previous));
        verifyNoInteractions(minimax);
    }

    @Test
    void wrongCloudDimensionsFailBeforeSavingNewClipOrRendering() throws Exception {
        project.setOutputResolution("2K");
        String previous = scenes.get(1).getVideoPath();
        when(probe.probe(eq("ffmpeg"), any(Path.class)))
                .thenReturn(new FfmpegMediaProbeService.MediaInfo(5, true, true, 864, 480));
        generate();
        assertEquals("FAILED", job.getStatus());
        assertTrue(job.getErrorMessage().contains("要求 2560x1440，实际 864x480"));
        assertEquals(previous, scenes.get(1).getVideoPath());
        assertEquals("existing-final.mp4", project.getResultVideoPath());
        verifyNoInteractions(minimax, render);
    }

    @AfterEach
    void cleanup() throws Exception {
        Path projectsRoot = Path.of("data/projects").toAbsolutePath().normalize();
        if (output != null && Files.isDirectory(output)) {
            assertEquals(projectsRoot, output.getParent()); assertTrue(output.getFileName().toString().startsWith("p-"));
            List<Path> files;
            try (var paths = Files.list(output)) { files = paths.toList(); }
            for (Path file : files) {
                assertTrue(file.getFileName().toString().startsWith("scene_")); assertTrue(Files.isRegularFile(file));
                Files.delete(file);
            }
            Files.delete(output);
        }
        if (root != null) {
            assertTrue(root.normalize().startsWith(Path.of("target").toAbsolutePath().normalize()));
            List<Path> files;
            try (var paths = Files.walk(root)) { files = paths.sorted(Comparator.reverseOrder()).toList(); }
            for (Path file : files) Files.deleteIfExists(file);
        }
    }
}
