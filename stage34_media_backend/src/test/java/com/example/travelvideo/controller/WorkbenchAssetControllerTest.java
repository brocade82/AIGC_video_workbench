package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.repository.AssetRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.service.AssetCatalogService;
import com.example.travelvideo.service.AssetLicenseService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class WorkbenchAssetControllerTest {
    @Test
    void catalogAcceptsOptionalKeywordAndKeepsExistingFilterParameters() throws Exception {
        AssetCatalogService catalog = mock(AssetCatalogService.class);
        var result = Map.<String, Object>of("total", 1, "items", List.of(Map.of("name", "南浔夕照.jpg")));
        when(catalog.catalog(0, 24, "image", "UNREVIEWED", true, "REAL", "南浔 夕照")).thenReturn(result);
        when(catalog.catalog(0, 40, null, null, false, null, null)).thenReturn(Map.of("total", 705, "items", List.of()));
        var controller = new WorkbenchAssetController(mock(AssetRepository.class), new AssetLicenseService(), catalog,
                mock(ProjectRepository.class), mock(ComplianceRecordRepository.class), "", "./data");
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/assets/catalog")
                .param("q", "南浔 夕照").param("size", "24").param("type", "image").param("origin", "REAL")
                .param("license", "UNREVIEWED").param("recent", "true"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.total").value(1));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/assets/catalog"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.total").value(705));
        verify(catalog).catalog(0, 24, "image", "UNREVIEWED", true, "REAL", "南浔 夕照");
    }

    @Test
    void authorizationRequiresReviewerTokenAndEvidence() {
        AssetRepository assets = mock(AssetRepository.class);
        ComplianceRecordRepository records = mock(ComplianceRecordRepository.class);
        Asset asset = new Asset();
        asset.setId(5L);
        asset.setLicenseStatus("PENDING");
        when(assets.findById(5L)).thenReturn(Optional.of(asset));
        WorkbenchAssetController controller = new WorkbenchAssetController(assets,
                new AssetLicenseService(), mock(AssetCatalogService.class), mock(ProjectRepository.class),
                records, "review-secret", "./data");

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.updateLicense(5L, "wrong", Map.of("status", "AUTHORIZED")));
        assertThrows(IllegalArgumentException.class,
                () -> controller.updateLicense(5L, "review-secret", Map.of("status", "AUTHORIZED", "proof", "short")));
        controller.updateLicense(5L, "review-secret", Map.of(
                "status", "AUTHORIZED", "proof", "real-document-123", "owner", "权利人", "scope", "视频生成"));

        assertEquals("AUTHORIZED", asset.getLicenseStatus());
        assertEquals("real-document-123", asset.getProof());
        verify(records).save(any(com.example.travelvideo.entity.ComplianceRecord.class));
    }

    @Test
    void uploadWritesFileAndDatabaseRecord() throws Exception {
        Path target = Path.of("target").toAbsolutePath().normalize();
        Path root = Files.createTempDirectory(target, "asset-upload-");
        try {
            AssetRepository assets = mock(AssetRepository.class);
            when(assets.save(any(Asset.class))).thenAnswer(call -> {
                Asset asset = call.getArgument(0);
                asset.setId(42L);
                asset.prePersist();
                return asset;
            });
            WorkbenchAssetController controller = new WorkbenchAssetController(assets,
                    new AssetLicenseService(), mock(AssetCatalogService.class),
                    mock(ProjectRepository.class), mock(com.example.travelvideo.repository.ComplianceRecordRepository.class),
                    "", root.toString());
            byte[] content = new byte[] {1, 2, 3, 4};
            MockMultipartFile file = new MockMultipartFile("file", "sample.png", "image/png", content);

            var response = controller.upload(file, "官方素材库");

            assertEquals(42L, response.get("id"));
            assertEquals("PENDING", response.get("licenseStatus"));
            assertTrue(String.valueOf(response.get("url")).startsWith("/data/assets/uploads/"));
            Path saved = root.resolve("assets/uploads").resolve(
                    String.valueOf(response.get("url")).substring("/data/assets/uploads/".length()));
            assertArrayEquals(content, Files.readAllBytes(saved));
            var real = controller.uploadPartitioned(file, "摄影", "REAL", "西湖实拍", "https://example.test/photo");
            assertEquals("REAL", real.get("imageOrigin")); assertEquals("web", real.get("sourceType"));
            assertTrue(String.valueOf(real.get("url")).startsWith("/data/assets/real/uploads/"));
            var ai = controller.uploadPartitioned(file, "AI", "AI", "西湖 AI 图", "");
            assertEquals("AI", ai.get("imageOrigin"));
            assertTrue(String.valueOf(ai.get("url")).startsWith("/data/assets/ai/uploads/"));
            assertThrows(IllegalArgumentException.class, () -> controller.uploadPartitioned(file, "", "WRONG", "", ""));
        } finally {
            if (root.normalize().startsWith(target)) {
                List<Path> files;
                try (var walk = Files.walk(root)) {
                    files = walk.sorted(Comparator.reverseOrder()).toList();
                }
                for (Path file : files) Files.deleteIfExists(file);
            }
        }
    }
}
