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
    private RealMediaGenerationService service;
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
        when(jobs.findById(41L)).thenReturn(Optional.of(job));
        when(projects.findById(project.getId())).thenReturn(Optional.of(project));
        when(shots.findByProjectIdOrderBySceneNo(project.getId())).thenReturn(scenes);
        when(voice.label(project)).thenReturn("Edge TTS");
        when(voice.generatedPath(eq(project), any(Path.class), anyInt())).thenAnswer(invocation ->
                ((Path) invocation.getArgument(1)).resolve("scene_" + invocation.getArgument(2) + "_edge_voice.wav"));
        when(comfy.dimensionsFor("16:9", true)).thenReturn(new ComfyUiImageToVideoProvider.Dimensions(320, 192));
        when(comfy.generateNew(any(), anyString(), anyInt(), any(), eq("16:9"))).thenAnswer(invocation -> {
            // 图生视频必须使用目标镜头保存的红色图片，并将该镜头提示词传给平台。
            BufferedImage frame = ImageIO.read(((Path) invocation.getArgument(0)).toFile());
            assertEquals(320, frame.getWidth()); assertEquals(192, frame.getHeight());
            int center = frame.getRGB(160, 96);
            assertTrue(((center >> 16) & 255) > ((center >> 8) & 255) + 80);
            assertTrue(((String) invocation.getArgument(1)).contains("镜头2"));
            Path destination = invocation.getArgument(3);
            byte[] content = new byte[12 * 1024]; content[0] = (byte) generationCount.incrementAndGet();
            Files.write(destination, content);
            return destination.toString();
        });
        service = new RealMediaGenerationService(minimax, comfy, voice, rag, mock(AssetCatalogService.class),
                new FileValidationService(), render, jobs, projects, shots, music);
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
        when(comfy.generateNew(any(), anyString(), anyInt(), any(), anyString()))
                .thenThrow(new java.io.IOException("模拟平台失败"));
        generate();
        assertEquals("FAILED", job.getStatus()); assertTrue(job.getErrorMessage().contains("模拟平台失败"));
        assertEquals(previous, scenes.get(1).getVideoPath()); assertArrayEquals(bytes, Files.readAllBytes(Path.of(previous)));
        assertEquals("existing-final.mp4", project.getResultVideoPath());
        verify(shots, never()).save(scenes.get(0)); verify(shots, never()).save(scenes.get(2));
        verifyNoInteractions(minimax, music, render);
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
        verify(music).prepare(eq(project), eq(scenes), eq(output));
        verifyNoInteractions(minimax, rag);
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
