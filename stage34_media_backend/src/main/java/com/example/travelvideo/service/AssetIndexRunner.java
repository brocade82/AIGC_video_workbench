package com.example.travelvideo.service;

import com.example.travelvideo.repository.JobRepository;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class AssetIndexRunner {
    private final AssetCatalogService catalog;
    private final AssetVectorService vectors;
    private final JobRepository jobs;
    public AssetIndexRunner(AssetCatalogService catalog, AssetVectorService vectors, JobRepository jobs) {
        this.catalog = catalog; this.vectors = vectors; this.jobs = jobs;
    }
    @Async public void run(Long id, String origin) {
        var job = jobs.findById(id).orElseThrow(); int done = 0, failed = 0;
        try {
            var images = catalog.allImages(origin);
            images = images.stream().filter(item -> java.util.Set.of("REAL", "AI").contains(item.get("imageOrigin"))).toList();
            job.setStatus("RUNNING"); job.setMessage("准备索引 " + images.size() + " 张图片"); jobs.save(job);
            for (var item : images) {
                job.setMessage("正在索引第 " + (done + 1) + " / " + images.size() + " 张图片"); jobs.save(job);
                try { vectors.index(item); } catch (Exception e) { failed++; job.setErrorMessage(e.getMessage()); }
                done++; job.setProgress((int) (100.0 * done / images.size())); jobs.save(job);
            }
            job.setProgress(100); job.setStatus(failed == 0 ? "COMPLETED" : "FAILED");
            job.setMessage("索引完成：成功 " + (done - failed) + " 张，失败 " + failed + " 张；成功索引已保留");
        } catch (Exception e) {
            job.setStatus("FAILED"); job.setMessage("索引失败：" + e.getMessage()); job.setErrorMessage(e.getMessage());
        }
        jobs.save(job);
    }
}
