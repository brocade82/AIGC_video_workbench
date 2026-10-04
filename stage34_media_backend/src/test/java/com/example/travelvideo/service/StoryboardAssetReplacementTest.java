package com.example.travelvideo.service;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 所有输入均为本地夹具，模拟项目用负数 ID，避免触碰真实项目。 */
class StoryboardAssetReplacementTest {
    private Path root;
    private Path output;
    private Project project;
    private Storyboard shot;
    private AssetRepository assets;
    private AssetUsageRepository usages;
    private ProjectRepository projects;
    private StoryboardRepository shots;
    private ComplianceRecordRepository records;
    private AssetCatalogService catalog;
    private WorkbenchProjectService service;

    @BeforeEach
    void prepare() throws Exception {
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "storyboard-assets-");
        project = new Project();
        project.setId(-Math.abs(System.nanoTime()));
        project.setResultVideoReady(true);
        output = Path.of("data/projects/p" + project.getId()).toAbsolutePath().normalize();
        assertFalse(Files.exists(output), "测试项目目录必须尚不存在");
        shot = new Storyboard();
        shot.setId(11L); shot.setProject(project); shot.setSceneNo(1);
        shot.setImagePath("old-image.png"); shot.setVideoPath("old-video.mp4");
        shot.setVoicePath("existing-voice.wav");
        assets = mock(AssetRepository.class); usages = mock(AssetUsageRepository.class);
        projects = mock(ProjectRepository.class); shots = mock(StoryboardRepository.class);
        records = mock(ComplianceRecordRepository.class);
        when(projects.findById(project.getId())).thenReturn(Optional.of(project));
        when(shots.findById(11L)).thenReturn(Optional.of(shot));
        RagAssetLibraryService rag = new RagAssetLibraryService(root.resolve("rag").toString());
        catalog = new AssetCatalogService(assets, usages, rag);
        service = new WorkbenchProjectService(projects, shots, mock(JobRepository.class), records,
                mock(WenlvAIProvider.class), mock(DemoStoryboardService.class), rag,
                catalog, mock(WorkbenchMediaOptionsService.class), new SafetyService(), false);
    }

    @AfterEach
    void cleanup() throws Exception {
        Path projectsRoot = Path.of("data/projects").toAbsolutePath().normalize();
        if (output != null && output.getParent().equals(projectsRoot)
                && output.getFileName().toString().startsWith("p-") && Files.isDirectory(output)) {
            // 只删除本测试直接生成的文件，空目录才可删除。
            List<Path> files;
            try (var paths = Files.list(output)) { files = paths.toList(); }
            for (Path file : files) {
                assertTrue(file.getFileName().toString().startsWith("scene_1_"));
                Files.delete(file);
            }
            Files.delete(output);
        }
        if (root != null && root.normalize().startsWith(Path.of("target").toAbsolutePath().normalize())) {
            List<Path> files;
            try (var paths = Files.walk(root)) { files = paths.sorted(Comparator.reverseOrder()).toList(); }
            for (Path file : files) Files.deleteIfExists(file);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"REAL", "AI"})
    void pendingImageIsCopiedAndSavedWithoutApprovingOrReplacingVoice(String origin) throws Exception {
        Path source = Files.writeString(root.resolve("upload.png"), "original-image-" + origin);
        Asset asset = new Asset(); asset.setId(7L); asset.setName("upload.png"); asset.setType("image");
        asset.setLicenseStatus("PENDING"); asset.setImageOrigin(origin); asset.setFilePath(source.toString());
        when(assets.findById(7L)).thenReturn(Optional.of(asset));
        when(usages.findById("upload:7")).thenReturn(Optional.empty());

        Map<String, Object> response = service.replaceStoryboardWithAsset(11L, 7L);

        assertEquals(Files.readString(source), Files.readString(Path.of(shot.getImagePath())));
        assertEquals(shot.getImagePath(), shot.getImageSourcePath());
        assertEquals(origin, shot.getImageOrigin()); assertEquals("7", shot.getSourceAssetKey());
        assertTrue(shot.isImageUserSelected()); assertNull(shot.getVideoPath());
        assertTrue(project.getRenderOutdated()); assertEquals("existing-voice.wav", shot.getVoicePath());
        assertEquals("PENDING", asset.getLicenseStatus()); assertNull(asset.getProof());
        assertEquals(shot.getImagePath(), response.get("imagePath"));
        assertTrue(String.valueOf(response.get("imageUrl")).startsWith("/data/projects/p-"));
        verify(shots).save(shot); verify(projects).save(project);
        verify(assets, never()).save(any());
        ArgumentCaptor<ComplianceRecord> audit = ArgumentCaptor.forClass(ComplianceRecord.class);
        verify(records).save(audit.capture());
        assertTrue(audit.getValue().getDetail().contains("PENDING"));
        assertFalse(audit.getValue().getDetail().contains("审核通过"));
    }

    @Test
    void ragImagesCanBeReplacedTwiceWithFreshPreviewPaths() throws Exception {
        Path rag = Files.createDirectories(root.resolve("rag/scenic"));
        Files.writeString(rag.resolve("first.png"), "first-image");
        Files.writeString(rag.resolve("second.png"), "second-image");
        when(usages.findById(any())).thenReturn(Optional.empty());

        service.replaceStoryboardImage(11L, "scenic/first.png");
        String firstPath = shot.getImagePath();
        shot.setVideoPath("first-generated.mp4");
        service.replaceStoryboardImage(11L, "scenic/second.png");

        assertNotEquals(firstPath, shot.getImagePath(), "图片 URL 必须变化以避免浏览器沿用旧预览");
        assertEquals("second-image", Files.readString(Path.of(shot.getImagePath())));
        assertEquals("first-image", Files.readString(Path.of(firstPath)));
        assertEquals("REAL", shot.getImageOrigin());
        assertEquals("rag:scenic/second.png", shot.getSourceAssetKey());
        assertTrue(shot.isImageUserSelected()); assertNull(shot.getVideoPath());
        assertTrue(project.getRenderOutdated());
        assertEquals("existing-voice.wav", shot.getVoicePath());
    }

    @Test
    void blockedImageCannotReplaceExistingStoryboard() throws Exception {
        Asset asset = new Asset(); asset.setId(7L); asset.setName("blocked.png"); asset.setType("image");
        asset.setLicenseStatus("BLOCKED");
        asset.setFilePath(Files.writeString(root.resolve("blocked.png"), "blocked-image").toString());
        when(assets.findById(7L)).thenReturn(Optional.of(asset));

        assertThrows(IllegalArgumentException.class, () -> service.replaceStoryboardWithAsset(11L, 7L));
        assertEquals("old-image.png", shot.getImagePath()); assertEquals("old-video.mp4", shot.getVideoPath());
        assertFalse(Files.exists(output)); verify(shots, never()).save(any());
        verify(records, never()).save(any());
    }
}
