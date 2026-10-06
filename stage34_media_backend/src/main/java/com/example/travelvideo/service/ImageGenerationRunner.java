package com.example.travelvideo.service;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.provider.WorkbenchImageProvider;
import com.example.travelvideo.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.example.travelvideo.entity.ImageGenerationJob;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ImageGenerationRunner {
    private final ImageGenerationJobRepository jobs;
    private final ImageGenerationItemRepository items;
    private final AssetRepository assets;
    private final List<WorkbenchImageProvider> providers;
    private final AssetVectorService vectors;
    private final Path data;
    private final TransactionTemplate transactions;
    private final Set<Long> active = ConcurrentHashMap.newKeySet();
    private final ImageGenerationInputService inputImages;
    public ImageGenerationRunner(ImageGenerationJobRepository jobs, ImageGenerationItemRepository items,
                                  AssetRepository assets, List<WorkbenchImageProvider> providers,
                                  AssetVectorService vectors, @Value("${file.storage.base-dir:./data}") String dataDir,
                                  PlatformTransactionManager transactionManager) {
        this.jobs = jobs; this.items = items; this.assets = assets; this.providers = providers; this.vectors = vectors;
        data = Path.of(dataDir).toAbsolutePath().normalize();
        inputImages = new ImageGenerationInputService(dataDir);
        transactions = new TransactionTemplate(transactionManager);
    }
    @Async public void run(Long id) {
        if (!active.add(id)) return;
        ImageGenerationJob job = null;
        try {
            job = jobs.findById(id).orElseThrow();
            String providerId = job.getProvider();
            var provider = providers.stream().filter(p -> p.id().equals(providerId)).findFirst().orElseThrow();
            if (!provider.isConfigured()) throw new IllegalArgumentException("文生图服务尚未配置");
            job.setStatus("RUNNING"); job.setFailed(0);
            var batch = items.findByJobIdOrderByImageNo(id);
            job.setCompleted((int) batch.stream().filter(item -> item.getAssetId() != null).count());
            jobs.save(job);
            for (var item : batch) {
                if (item.getAssetId() != null) continue;
                job.setCurrentImage(item.getImageNo()); job.setMessage("正在生成第 " + item.getImageNo() + " / " + job.getTotal() + " 张图片"); jobs.save(job);
                item.setStatus("RUNNING"); item.setErrorMessage(null); items.save(item);
                try {
                    Path output = data.resolve("assets/ai/generated/job_" + id + "/image_" + item.getImageNo() + ".png");
                    var references = job.getReferenceImageIds() == null || job.getReferenceImageIds().isBlank() ? List.<Path>of()
                            : Arrays.stream(job.getReferenceImageIds().split(",")).map(inputImages::resolve).toList();
                    var settings = new WorkbenchImageProvider.Settings(job.getSteps() == null ? 30 : job.getSteps(),
                            job.getCfg() == null ? 1 : job.getCfg(), job.getDenoise() == null ? 1 : job.getDenoise(),
                            Objects.requireNonNullElse(job.getSampler(), "euler"), Objects.requireNonNullElse(job.getScheduler(), "simple"),
                            Objects.requireNonNullElse(job.getFitMode(), "填充"), Objects.requireNonNullElse(job.getRefImageSize(), "自动"),
                            job.getOptimizePrompt() == null || job.getOptimizePrompt(), Objects.requireNonNullElse(job.getOptimizerLanguage(), "自动"));
                    provider.generate(new WorkbenchImageProvider.Request(job.getPrompt(), job.getNegativePrompt(),
                            job.getWidth(), job.getHeight(), item.getSeed(), Objects.requireNonNullElse(job.getMode(), "text-to-image"), references,
                            job.getMaskImageId() == null ? null : inputImages.resolve(job.getMaskImageId()), settings), output, item.getRemotePromptId(), remoteId -> {
                        item.setRemotePromptId(remoteId); items.save(item);
                    });
                    var image = javax.imageio.ImageIO.read(output.toFile());
                    if (image == null || image.getWidth() != job.getWidth() || image.getHeight() != job.getHeight())
                        throw new java.io.IOException("生成图片不可解码或尺寸与任务不一致");
                    Asset asset = new Asset(); asset.setName("AI 图片 " + id + "-" + item.getImageNo() + ".png");
                    asset.setType("image"); asset.setImageOrigin("AI"); asset.setSourceType("generated");
                    asset.setFilePath(output.toString()); asset.setSizeBytes(Files.size(output));
                    asset.setDescription(job.getPrompt()); asset.setSource("AI 生成 · " + job.getModel());
                    asset.setGenerationProvider(provider.id()); asset.setGenerationModel(job.getModel());
                    asset.setGenerationJobId(id); asset.setGenerationSeed(item.getSeed());
                    asset.setWidth(image.getWidth()); asset.setHeight(image.getHeight());
                    asset.setLicenseStatus("PENDING"); asset.setScope("待审核使用范围"); asset.setIndexStatus("PENDING");
                    Asset generated = asset;
                    try {
                        asset = transactions.execute(transaction -> {
                            Asset saved = assets.save(generated);
                            item.setAssetId(saved.getId()); item.setStatus("COMPLETED"); items.save(item);
                            return saved;
                        });
                    } catch (Exception error) { item.setAssetId(null); throw error; }
                    job.setCompleted(job.getCompleted() + 1); jobs.save(job);
                    Map<String, Object> entry = new HashMap<>(); entry.put("id", String.valueOf(asset.getId()));
                    entry.put("name", asset.getName()); entry.put("available", true); AssetCatalogService.addProvenance(entry, asset);
                    try { vectors.index(entry); } catch (Exception ignored) { /* 图片已保存，向量失败可独立重试。 */ }
                } catch (Exception error) {
                    if (item.getAssetId() != null) continue;
                    item.setStatus("FAILED"); item.setErrorMessage(error.getMessage()); items.save(item);
                    job.setFailed(job.getFailed() + 1); jobs.save(job);
                }
            }
            job.setCurrentImage(null);
            job.setStatus(job.getFailed() == 0 ? "COMPLETED" : job.getCompleted() > 0 ? "PARTIAL" : "FAILED");
            job.setMessage("已保存 " + job.getCompleted() + " 张图片，失败 " + job.getFailed() + " 张");
        } catch (Exception error) {
            if (job != null) { job.setStatus("FAILED"); job.setMessage(error.getMessage()); }
        } finally {
            try { if (job != null) jobs.save(job); }
            finally { active.remove(id); }
        }
    }
}
