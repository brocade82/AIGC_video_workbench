package com.example.travelvideo.controller;
import com.example.travelvideo.entity.Job;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/assets/vector")
public class AssetVectorController {
    private final AssetVectorService vectors;
    private final AssetCatalogService catalog;
    private final AssetIndexRunner runner;
    private final JobRepository jobs;
    public AssetVectorController(AssetVectorService vectors, AssetCatalogService catalog, AssetIndexRunner runner, JobRepository jobs) {
        this.vectors = vectors; this.catalog = catalog; this.runner = runner; this.jobs = jobs;
    }
    @GetMapping("/options") public Map<String, Object> options() {
        return Map.of("available", vectors.isConfigured(), "description", "按图片描述或生成提示词检索；真实图片与 AI 图片分别建索引");
    }
    @GetMapping("/search") public Map<String, Object> search(@RequestParam String query,
            @RequestParam(defaultValue = "ALL") String origin, @RequestParam(defaultValue = "40") int limit) throws Exception {
        var result = vectors.search(query, origin, limit); return Map.of("items", result, "total", result.size());
    }
    @PostMapping("/rebuild") public synchronized Job rebuild(@RequestBody Map<String, String> body) {
        if (!vectors.isConfigured()) throw new IllegalArgumentException("向量化服务尚未配置");
        String origin = body.getOrDefault("origin", "ALL"); AssetVectorService.partitions(origin);
        if (jobs.findByProjectIdAndJobType(null, "ASSET_INDEX").stream()
                .anyMatch(j -> Set.of("QUEUED", "RUNNING").contains(j.getStatus()))) throw new IllegalArgumentException("索引任务正在执行");
        Job job = new Job(); job.setJobType("ASSET_INDEX"); job.setStatus("QUEUED"); job.setProgress(0); job.setMessage("等待图片索引");
        job = jobs.saveAndFlush(job); runner.run(job.getId(), "ALL".equalsIgnoreCase(origin) ? null : origin); return job;
    }
    @PostMapping("/index") public Map<String, String> index(@RequestBody Map<String, String> body) throws Exception {
        if (!vectors.isConfigured()) throw new IllegalArgumentException("向量化服务尚未配置");
        String key = body.get("assetId");
        var item = catalog.allImages(null).stream().filter(i -> Objects.equals(key, i.get("id"))).findFirst().orElseThrow();
        vectors.index(item); return Map.of("status", "INDEXED");
    }
}
