package com.example.travelvideo.controller;

import com.example.travelvideo.config.ImageModuleProperties;
import com.example.travelvideo.entity.*;
import com.example.travelvideo.provider.WorkbenchImageProvider;
import com.example.travelvideo.repository.*;
import com.example.travelvideo.service.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/api/workbench/image-jobs")
public class WorkbenchImageController {
    public record Create(String provider, String prompt, String negativePrompt, Integer width, Integer height, Integer count, Long seed,
                         String mode, List<String> referenceImageIds, String maskImageId, Integer steps, Double cfg, Double denoise,
                         String sampler, String scheduler, String fitMode, String refImageSize, Boolean optimizePrompt, String optimizerLanguage) {
        public Create(String provider, String prompt, String negativePrompt, Integer width, Integer height, Integer count, Long seed) {
            this(provider, prompt, negativePrompt, width, height, count, seed, null, null, null, null, null, null, null, null, null, null, null, null);
        }
    }
    private final ImageGenerationJobRepository jobs;
    private final ImageGenerationItemRepository items;
    private final AssetRepository assets;
    private final List<WorkbenchImageProvider> providers;
    private final ImageGenerationRunner runner;
    private final ImageModuleProperties config;
    private final SafetyService safety;
    private final TransactionTemplate transactions;
    private final ImageGenerationInputService inputImages;
    public WorkbenchImageController(ImageGenerationJobRepository jobs, ImageGenerationItemRepository items,
                                     AssetRepository assets, List<WorkbenchImageProvider> providers,
                                     ImageGenerationRunner runner, ImageModuleProperties config, SafetyService safety,
                                     PlatformTransactionManager transactionManager, ImageGenerationInputService inputImages) {
        this.jobs = jobs; this.items = items; this.assets = assets; this.providers = providers;
        this.runner = runner; this.config = config; this.safety = safety;
        this.transactions = new TransactionTemplate(transactionManager);
        this.inputImages = inputImages;
    }
    @GetMapping("/options") public Map<String, Object> options() {
        return Map.of("providers", providers.stream().map(p -> Map.of("id", p.id(), "label", p.label(),
                        "available", p.isConfigured(), "description", p.isConfigured() ? "配置已启用" : "尚未配置云端地址与工作流",
                        "modes", p.supportsImageEditing() ? List.of("text-to-image", "image-to-image") : List.of("text-to-image"),
                        "settings", p.options())).toList(),
                "maxCount", config.getMaxCount(), "maxDimension", config.getMaxDimension(), "maxPixels", config.getMaxPixels());
    }
    @PostMapping(value = "/inputs", consumes = "multipart/form-data")
    public Map<String, Object> uploadInput(@RequestParam("file") MultipartFile file) throws Exception { return inputImages.save(file); }
    @GetMapping public List<Map<String, Object>> list() { return jobs.findTop30ByOrderByIdDesc().stream().map(job -> detail(job.getId())).toList(); }
    @GetMapping("/{id}") public Map<String, Object> detail(@PathVariable Long id) {
        var job = jobs.findById(id).orElseThrow(() -> new IllegalArgumentException("图片任务不存在"));
        List<Map<String, Object>> results = new ArrayList<>();
        for (var item : items.findByJobIdOrderByImageNo(id)) {
            Map<String, Object> result = new LinkedHashMap<>(); result.put("imageNo", item.getImageNo());
            result.put("status", item.getStatus()); result.put("error", item.getErrorMessage());
            result.put("assetId", item.getAssetId()); result.put("seed", item.getSeed());
            if (item.getAssetId() != null) {
                var asset = assets.findById(item.getAssetId()).orElse(null);
                if (asset == null) {
                    result.put("status", "REMOVED"); result.put("assetId", null);
                } else {
                    result.put("url", AssetProvenance.url(asset.getFilePath()));
                    result.put("indexStatus", asset.getIndexStatus());
                    result.put("licenseStatus", asset.getLicenseStatus());
                }
            }
            results.add(result);
        }
        Map<String, Object> result = new LinkedHashMap<>(); result.put("job", job); result.put("items", results); return result;
    }
    @PostMapping public synchronized Map<String, Object> create(@RequestBody Create request) {
        if (request.prompt() == null || request.prompt().isBlank() || request.prompt().length() > 2000)
            throw new IllegalArgumentException("图片描述应为 1 至 2000 字");
        if (request.negativePrompt() != null && request.negativePrompt().length() > 2000) throw new IllegalArgumentException("反向描述不能超过 2000 字");
        safety.requireSafe("图片描述", request.prompt(), true);
        safety.requireSafe("反向描述", request.negativePrompt(), true);
        var provider = providers.stream().filter(p -> p.id().equals(request.provider())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("不支持的文生图服务"));
        if (!provider.isConfigured()) throw new IllegalArgumentException("文生图服务尚未配置，不能提交任务");
        String mode = request.mode() == null ? "text-to-image" : request.mode();
        if (!Set.of("text-to-image", "image-to-image").contains(mode)) throw new IllegalArgumentException("图片生成模式无效");
        List<String> references = request.referenceImageIds() == null ? List.of() : List.copyOf(request.referenceImageIds());
        if ("image-to-image".equals(mode)) {
            if (!provider.supportsImageEditing()) throw new IllegalArgumentException("所选服务不支持图生图");
            if (references.isEmpty() || references.size() > 10) throw new IllegalArgumentException("图生图需要 1-10 张参考图");
        } else if (!references.isEmpty() || request.maskImageId() != null && !request.maskImageId().isBlank())
            throw new IllegalArgumentException("文生图不接受参考图或遮罩");
        references.forEach(inputImages::resolve);
        String maskId = request.maskImageId() == null || request.maskImageId().isBlank() ? null : request.maskImageId();
        if (maskId != null) {
            try {
                var mask = javax.imageio.ImageIO.read(inputImages.resolve(maskId).toFile());
                var first = javax.imageio.ImageIO.read(inputImages.resolve(references.get(0)).toFile());
                if (mask.getWidth() != first.getWidth() || mask.getHeight() != first.getHeight())
                    throw new IllegalArgumentException("遮罩尺寸必须与第一张参考图一致");
            } catch (java.io.IOException error) { throw new IllegalArgumentException("无法读取参考图或遮罩", error); }
        }
        var settings = new WorkbenchImageProvider.Settings(request.steps() == null ? 30 : request.steps(),
                request.cfg() == null ? 1 : request.cfg(), request.denoise() == null ? 1 : request.denoise(),
                Objects.requireNonNullElse(request.sampler(), "euler"), Objects.requireNonNullElse(request.scheduler(), "simple"),
                Objects.requireNonNullElse(request.fitMode(), "填充"), Objects.requireNonNullElse(request.refImageSize(), "自动"),
                request.optimizePrompt() == null || request.optimizePrompt(), Objects.requireNonNullElse(request.optimizerLanguage(), "自动"));
        if (settings.steps() < 1 || settings.steps() > 150 || !Double.isFinite(settings.cfg()) || settings.cfg() < 0 || settings.cfg() > 20
                || !Double.isFinite(settings.denoise()) || settings.denoise() <= 0 || settings.denoise() > 1)
            throw new IllegalArgumentException("采样步数需为 1-150，CFG 为 0-20，降噪为大于 0 且不超过 1");
        if (provider.supportsImageEditing()) {
            var choices = provider.options();
            for (var entry : Map.of("samplers", settings.sampler(), "schedulers", settings.scheduler(), "fitModes", settings.fitMode(),
                    "refImageSizes", settings.refImageSize(), "optimizerLanguages", settings.optimizerLanguage()).entrySet()) {
                if (!(choices.get(entry.getKey()) instanceof List<?> values) || !values.contains(entry.getValue()))
                    throw new IllegalArgumentException("工作流不支持所选参数：" + entry.getKey());
            }
        } else if (request.steps() != null || request.cfg() != null || request.denoise() != null || request.sampler() != null
                || request.scheduler() != null || request.fitMode() != null || request.refImageSize() != null
                || request.optimizePrompt() != null || request.optimizerLanguage() != null)
            throw new IllegalArgumentException("所选服务没有开放这些采样参数，请选择 Qwen");
        int width = request.width() == null ? 1024 : request.width(), height = request.height() == null ? 1024 : request.height();
        int count = request.count() == null ? 1 : request.count();
        if (width < 64 || height < 64 || width > config.getMaxDimension() || height > config.getMaxDimension()
                || width % 32 != 0 || height % 32 != 0 || (long) width * height > config.getMaxPixels())
            throw new IllegalArgumentException("图片尺寸需为 32 的倍数，且不能超过配置的最大尺寸和像素数");
        if (count < 1 || count > config.getMaxCount()) throw new IllegalArgumentException("图片数量超出允许范围");
        long seed = request.seed() == null ? java.util.concurrent.ThreadLocalRandom.current().nextLong(1L << 50) : request.seed();
        if (seed < 0 || seed > (1L << 53) - count) throw new IllegalArgumentException("种子应为非负且不超过安全整数范围");
        Long id = transactions.execute(transaction -> {
            if (hasActiveJob()) throw new IllegalArgumentException("已有图片生成任务正在执行，请完成后再提交");
            var job = new ImageGenerationJob(); job.setProvider(provider.id()); job.setModel(provider.label());
            job.setPrompt(request.prompt().trim()); job.setNegativePrompt(Objects.toString(request.negativePrompt(), ""));
            job.setWidth(width); job.setHeight(height); job.setTotal(count);
            job.setMode(mode); job.setReferenceImageIds(String.join(",", references)); job.setMaskImageId(maskId);
            job.setSteps(settings.steps()); job.setCfg(settings.cfg()); job.setDenoise(settings.denoise());
            job.setSampler(settings.sampler()); job.setScheduler(settings.scheduler()); job.setFitMode(settings.fitMode());
            job.setRefImageSize(settings.refImageSize()); job.setOptimizePrompt(settings.optimizePrompt()); job.setOptimizerLanguage(settings.optimizerLanguage());
            job.setStatus("QUEUED"); job.setMessage("等待生成"); job = jobs.saveAndFlush(job);
            for (int i = 1; i <= count; i++) {
                var item = new ImageGenerationItem();
                item.setJobId(job.getId()); item.setImageNo(i); item.setSeed(seed + i - 1); items.saveAndFlush(item);
            }
            return job.getId();
        });
        // 任务和所有条目提交后再启动异步执行，避免读到未提交或不完整的数据。
        runner.run(id); return detail(id);
    }
    @PostMapping("/{id}/retry-failed") public synchronized Map<String, Object> retry(@PathVariable Long id) {
        transactions.executeWithoutResult(transaction -> {
            var job = jobs.findById(id).orElseThrow();
            if (!Set.of("FAILED", "PARTIAL", "INTERRUPTED").contains(job.getStatus()))
                throw new IllegalArgumentException("任务当前不可重试");
            if (providers.stream().noneMatch(p -> p.id().equals(job.getProvider()) && p.isConfigured()))
                throw new IllegalArgumentException("文生图服务尚未配置");
            if (hasActiveJob()) throw new IllegalArgumentException("已有图片生成任务正在执行");
            job.setStatus("QUEUED"); job.setMessage("等待重试未完成图片"); jobs.saveAndFlush(job);
        });
        runner.run(id); return detail(id);
    }
    private boolean hasActiveJob() {
        return jobs.findAll().stream().anyMatch(j -> "QUEUED".equals(j.getStatus()) || "RUNNING".equals(j.getStatus()));
    }
}
