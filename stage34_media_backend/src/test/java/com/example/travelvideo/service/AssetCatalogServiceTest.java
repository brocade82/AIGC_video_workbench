package com.example.travelvideo.service;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.entity.AssetUsage;
import com.example.travelvideo.repository.AssetRepository;
import com.example.travelvideo.repository.AssetUsageRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssetCatalogServiceTest {
    private Path root;

    @BeforeEach
    void prepare() throws Exception {
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath().normalize(), "asset-catalog-");
    }

    @AfterEach
    void cleanup() throws Exception {
        Path target = Path.of("target").toAbsolutePath().normalize();
        if (root == null || !root.normalize().startsWith(target)) return;
        List<Path> files;
        try (var walk = Files.walk(root)) {
            files = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path file : files) Files.deleteIfExists(file);
    }

    @Test
    @SuppressWarnings("unchecked")
    void keywordSearchUsesEntireCatalogBeforePaginationAndKeepsGlobalCounts() throws Exception {
        Path rag = Files.createDirectories(root.resolve("rag/scenic/西湖"));
        for (int i = 0; i < 120; i++) Files.writeString(rag.resolve("朝霞_" + i + ".jpg"), "fixture");
        Files.writeString(rag.resolve("特殊晚霞.jpg"), "fixture");
        AssetRepository assets = mock(AssetRepository.class);
        AssetUsageRepository usage = mock(AssetUsageRepository.class);
        when(assets.findAll()).thenReturn(List.of());
        when(usage.findAll()).thenReturn(List.of());
        var service = new AssetCatalogService(assets, usage, new RagAssetLibraryService(root.resolve("rag").toString()));

        var found = service.catalog(0, 24, "image", "UNREVIEWED", false, "REAL", " 西湖 晚霞 ");
        assertEquals(1, found.get("total"));
        assertEquals("特殊晚霞.jpg", ((List<Map<String, Object>>) found.get("items")).get(0).get("name"));
        assertEquals(121L, ((Map<String, Long>) found.get("counts")).get("image"));
        var second = service.catalog(1, 24, "image", "", false, "REAL", "朝霞");
        assertEquals(120, second.get("total"));
        assertEquals(24, ((List<?>) second.get("items")).size());
        assertEquals(121, service.catalog(0, 24, "image", "", false, "", "　 ").get("total"));
        assertEquals(0, service.catalog(0, 24, "image", "", false, "", "[not-a-regex]").get("total"));
        assertThrows(IllegalArgumentException.class, () -> service.catalog(0, 24, "", "", false, "", "x".repeat(201)));
    }

    @Test
    void keywordSearchMatchesNamesDescriptionsSourcesAndSavedAiPromptsWithFilters() {
        Asset real = imageAsset(1L, "PENDING"); real.setName("West Lake.JPG"); real.setImageOrigin("REAL");
        real.setDescription("杭州西湖朝霞"); real.setSource("浙江文旅官方素材");
        real.setUploadedAt(LocalDateTime.now());
        Asset ai = imageAsset(2L, "AUTHORIZED"); ai.setName("AI 图片 2-1.png"); ai.setImageOrigin("AI");
        ai.setDescription("Nanxun Ancient Town, warm sunset，西湖灵感"); ai.setProof("reviewed-proof");
        Asset unknown = imageAsset(3L, "PENDING"); unknown.setDescription("西湖照片");
        AssetRepository assets = mock(AssetRepository.class);
        AssetUsageRepository usage = mock(AssetUsageRepository.class);
        when(assets.findAll()).thenReturn(List.of(real, ai, unknown)); when(usage.findAll()).thenReturn(List.of());
        var service = new AssetCatalogService(assets, usage, new RagAssetLibraryService(root.resolve("rag").toString()));

        assertEquals(1, service.catalog(0, 24, "image", "", false, "", "ＷＥＳＴ　ｌａｋｅ").get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "", false, "", "朝霞 官方").get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "REVIEWED", false, "AI", "NANXUN sunset").get("total"));
        assertEquals(0, service.catalog(0, 24, "image", "", false, "REAL", "Nanxun").get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "", true, "", "西湖").get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "UNREVIEWED", false, "UNKNOWN", "西湖").get("total"));
        assertEquals(0, service.catalog(0, 24, "audio", "", false, "", "西湖").get("total"));
    }

    @Test
    void unreviewedFilterIncludesRagPendingAndLegacyButExcludesReviewedAndBlocked() throws Exception {
        Path rag = Files.createDirectories(root.resolve("rag"));
        Files.writeString(rag.resolve("local.png"), "rag");
        Asset pending = imageAsset(1L, "PENDING");
        Asset legacy = imageAsset(2L, "AUTHORIZED");
        legacy.setProof("LIC-BE-old");
        Asset reviewed = imageAsset(3L, "AUTHORIZED");
        reviewed.setProof("reviewed-proof-3");
        Asset blocked = imageAsset(4L, "BLOCKED");
        AssetRepository assets = mock(AssetRepository.class);
        AssetUsageRepository usage = mock(AssetUsageRepository.class);
        when(assets.findAll()).thenReturn(List.of(pending, legacy, reviewed, blocked));
        when(usage.findAll()).thenReturn(List.of());
        AssetCatalogService service = new AssetCatalogService(assets, usage, new RagAssetLibraryService(rag.toString()));

        assertEquals(5, service.catalog(0, 24, "image", "", false).get("total"));
        assertEquals(3, service.catalog(0, 24, "image", "UNREVIEWED", false).get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "REVIEWED", false).get("total"));
        assertEquals(1, service.catalog(0, 24, "image", "BLOCKED", false).get("total"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PENDING", "AUTHORIZED"})
    void selectingUnreviewedImageDoesNotGrantAuthorization(String status) throws Exception {
        Asset asset = imageAsset(7L, status);
        asset.setFilePath(Files.writeString(root.resolve("upload.png"), "image").toString());
        AssetRepository assets = mock(AssetRepository.class);
        when(assets.findById(7L)).thenReturn(Optional.of(asset));
        AssetCatalogService service = new AssetCatalogService(assets, mock(AssetUsageRepository.class),
                new RagAssetLibraryService(root.resolve("rag").toString()));

        assertEquals(asset, service.requireSelectableImage(7L));
        assertEquals(status, asset.getLicenseStatus());
        assertEquals(null, asset.getProof());
    }

    @Test
    void selectableImagesRejectBlockedMissingAndNonImages() throws Exception {
        Asset asset = imageAsset(7L, "BLOCKED");
        asset.setFilePath(Files.writeString(root.resolve("upload.png"), "image").toString());
        AssetRepository assets = mock(AssetRepository.class);
        when(assets.findById(7L)).thenReturn(Optional.of(asset));
        AssetCatalogService service = new AssetCatalogService(assets, mock(AssetUsageRepository.class),
                new RagAssetLibraryService(root.resolve("rag").toString()));

        assertThrows(IllegalArgumentException.class, () -> service.requireSelectableImage(7L));
        asset.setLicenseStatus("PENDING");
        asset.setType("video");
        assertThrows(IllegalArgumentException.class, () -> service.requireSelectableImage(7L));
        asset.setType("image");
        asset.setFilePath(root.resolve("missing.png").toString());
        assertThrows(IllegalArgumentException.class, () -> service.requireSelectableImage(7L));
        assertThrows(IllegalArgumentException.class, () -> service.requireSelectableImage(null));
    }

    private Asset imageAsset(Long id, String status) {
        Asset asset = new Asset();
        asset.setId(id); asset.setName("image-" + id + ".png"); asset.setType("image");
        asset.setLicenseStatus(status);
        return asset;
    }

    @Test
    @SuppressWarnings("unchecked")
    void includesAllRagImagesAndUploadsInCountsAndRecent() throws Exception {
        Path scenic = Files.createDirectories(root.resolve("rag/scenic"));
        for (int i = 0; i < 501; i++) {
            Files.writeString(scenic.resolve("image_" + i + ".png"), "image");
        }
        Path intangible = Files.createDirectories(root.resolve("rag/intangible"));
        Files.writeString(intangible.resolve("craft.png"), "image");
        Path uploaded = Files.writeString(root.resolve("uploaded.png"), "uploaded");
        Asset asset = new Asset();
        asset.setId(7L);
        asset.setName("uploaded.png");
        asset.setType("image");
        asset.setFilePath(uploaded.toString());
        asset.setLicenseStatus("AUTHORIZED");
        asset.setUploadedAt(LocalDateTime.of(2026, 9, 27, 10, 0));
        AssetUsage used = new AssetUsage();
        used.setAssetKey("rag:scenic/image_0.png");
        used.setLastUsedAt(LocalDateTime.of(2026, 9, 27, 11, 0));

        AssetRepository assets = mock(AssetRepository.class);
        AssetUsageRepository usage = mock(AssetUsageRepository.class);
        when(assets.findAll()).thenReturn(List.of(asset));
        when(usage.findAll()).thenReturn(List.of(used));
        when(assets.findById(7L)).thenReturn(Optional.of(asset));
        AssetCatalogService service = new AssetCatalogService(assets, usage,
                new RagAssetLibraryService(root.resolve("rag").toString()));

        Map<String, Object> firstPage = service.catalog(0, 100, "", "", false);
        Map<String, Long> counts = (Map<String, Long>) firstPage.get("counts");
        assertEquals(503L, counts.get("image"));
        assertEquals(1L, counts.get("authorized"));
        assertEquals(503, firstPage.get("total"));
        assertTrue(((List<Map<String, Object>>) firstPage.get("items")).stream()
                .anyMatch(item -> "rag:intangible/craft.png".equals(item.get("id"))));
        assertEquals(3, ((List<?>) service.catalog(5, 100, "", "", false).get("items")).size());

        Map<String, Object> recent = service.catalog(0, 40, "", "", true);
        assertEquals(2, recent.get("total"));
        List<Map<String, Object>> recentItems = (List<Map<String, Object>>) recent.get("items");
        assertEquals("rag:scenic/image_0.png", recentItems.get(0).get("id"));
        assertEquals("7", recentItems.get(1).get("id"));
        assertEquals(List.of(asset), service.requireAuthorizedImages(List.of(7L)));
        assertThrows(IllegalArgumentException.class, () -> service.requireReviewedImages(List.of(7L)));
        asset.setProof("LIC-BE-12345");
        assertThrows(IllegalArgumentException.class, () -> service.requireReviewedImages(List.of(7L)));
        assertEquals(1, service.catalog(0, 40, "image", "LEGACY", false).get("total"));
        asset.setProof("verified-document-123");
        assertEquals(List.of(asset), service.requireReviewedImages(List.of(7L)));
        assertEquals(1, service.catalog(0, 40, "image", "REVIEWED", false).get("total"));
        assertEquals(0, service.catalog(0, 40, "image", "LEGACY", false).get("total"));

        asset.setLicenseStatus("BLOCKED");
        assertThrows(IllegalArgumentException.class, () -> service.requireAuthorizedImages(List.of(7L)));
    }
}
