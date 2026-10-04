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

@RestController @RequestMapping("/api/workbench/image-jobs")
public class WorkbenchImageController {
    public record Create(String provider, String prompt, String negativePrompt, Integer width, Integer height, Integer count, Long seed) {}
    private final ImageGenerationJobRepository jobs;
    private final ImageGenerationItemRepository items;
    private final AssetRepository assets;
    private final List<WorkbenchImageProvider> providers;
    private final ImageGenerationRunner runner;
    private final ImageModuleProperties config;
    private final SafetyService safety;
    private final TransactionTemplate transactions;
    public WorkbenchImageController(ImageGenerationJobRepository jobs, ImageGenerationItemRepository items,
                                     AssetRepository assets, List<WorkbenchImageProvider> providers,
                                     ImageGenerationRunner runner, ImageModuleProperties config, SafetyService safety,
                                     PlatformTransactionManager transactionManager) {
        this.jobs = jobs; this.items = items; this.assets = assets; this.providers = providers;
        this.runner = runner; this.config = config; this.safety = safety;
        this.transactions = new TransactionTemplate(transactionManager);
    }
    @GetMapping("/options") public Map<String, Object> options() {
        return Map.of("providers", providers.stream().map(p -> Map.of("id", p.id(), "label", p.label(),
                        "available", p.isConfigured(), "description", p.isConfigured() ? "配置已启用" : "尚未配置云端地址与工作流")).toList(),
                "maxCount", config.getMaxCount(), "maxDimension", config.getMaxDimension(), "maxPixels", config.getMaxPixels());
    }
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
