package com.example.travelvideo.service;

import com.example.travelvideo.entity.*;
import com.example.travelvideo.provider.WorkbenchImageProvider;
import com.example.travelvideo.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ImageGenerationRunnerTest {
    @TempDir Path temp;

    @Test void keepsSuccessfulImagesAndRetriesOnlyFailedItemEvenIfVectorIndexFails() throws Exception {
        var jobs = mock(ImageGenerationJobRepository.class);
        var items = mock(ImageGenerationItemRepository.class);
        var assets = mock(AssetRepository.class);
        var vectors = mock(AssetVectorService.class);
        doThrow(new IllegalArgumentException("未配置向量化")).when(vectors).index(any());
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(call -> mock(TransactionStatus.class));
        ImageGenerationJob job = new ImageGenerationJob(); job.setId(7L); job.setProvider("fixture");
        job.setModel("本地固件"); job.setPrompt("西湖"); job.setNegativePrompt("");
        job.setWidth(64); job.setHeight(64); job.setTotal(2); job.setStatus("QUEUED");
        var sourceBytes = new java.io.ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png", sourceBytes);
        var inputService = new ImageGenerationInputService(temp.toString());
        String referenceId = (String) inputService.save(new org.springframework.mock.web.MockMultipartFile(
                "file", "参考图.png", "image/png", sourceBytes.toByteArray())).get("id");
        job.setMode("image-to-image"); job.setReferenceImageIds(referenceId);
        job.setSteps(8); job.setCfg(1.5); job.setDenoise(0.75); job.setSampler("euler"); job.setScheduler("simple");
        job.setFitMode("裁剪"); job.setRefImageSize("768"); job.setOptimizePrompt(false); job.setOptimizerLanguage("English");
        when(jobs.findById(7L)).thenReturn(Optional.of(job));
        var first = new ImageGenerationItem(); first.setJobId(7L); first.setImageNo(1); first.setSeed(100L);
        var second = new ImageGenerationItem(); second.setJobId(7L); second.setImageNo(2); second.setSeed(101L);
        when(items.findByJobIdOrderByImageNo(7L)).thenReturn(List.of(first, second));
        List<Asset> registered = new ArrayList<>();
        when(assets.save(any(Asset.class))).thenAnswer(call -> {
            Asset asset = call.getArgument(0); asset.setId((long) registered.size() + 1); registered.add(asset); return asset;
        });
        List<Long> calledSeeds = new ArrayList<>(); AtomicInteger failures = new AtomicInteger();
        WorkbenchImageProvider provider = new WorkbenchImageProvider() {
            public String id() { return "fixture"; }
            public String label() { return "本地固件"; }
            public boolean isConfigured() { return true; }
            public void generate(Request input, Path output, String resume, Consumer<String> submitted) throws Exception {
                assertEquals("image-to-image", input.mode()); assertEquals(List.of(inputService.resolve(referenceId)), input.referenceImages());
                assertEquals(new WorkbenchImageProvider.Settings(8, 1.5, 0.75, "euler", "simple", "裁剪", "768", false, "English"), input.settings());
                calledSeeds.add(input.seed());
                if (resume == null) submitted.accept("remote-" + input.seed());
                if (input.seed() == 101L && failures.getAndIncrement() == 0) throw new java.io.IOException("下载暂时失败");
                if (input.seed() == 101L) assertEquals("remote-101", resume);
                Files.createDirectories(output.getParent());
                ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png", output.toFile());
            }
        };
        var runner = new ImageGenerationRunner(jobs, items, assets, List.of(provider), vectors, temp.toString(), transactionManager);
        runner.run(7L);
        assertEquals("PARTIAL", job.getStatus()); assertEquals(1, job.getCompleted()); assertEquals(1, job.getFailed());
        assertEquals(1L, first.getAssetId()); assertNull(second.getAssetId());
        Asset saved = registered.get(0);
        assertEquals("AI", AssetProvenance.origin(saved)); assertEquals("generated", saved.getSourceType());
        assertEquals("PENDING", saved.getLicenseStatus()); assertEquals("PENDING", saved.getIndexStatus());
        Path file = Path.of(saved.getFilePath()); assertTrue(file.startsWith(temp.resolve("assets/ai/generated/job_7")));
        byte[] original = Files.readAllBytes(file);
        runner.run(7L);
        assertEquals("COMPLETED", job.getStatus()); assertEquals(2, job.getCompleted()); assertEquals(0, job.getFailed());
        assertEquals(List.of(100L, 101L, 101L), calledSeeds); assertEquals(2, registered.size());
        assertArrayEquals(original, Files.readAllBytes(file)); assertEquals(2L, second.getAssetId());
    }
}
