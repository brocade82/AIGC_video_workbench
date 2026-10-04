package com.example.travelvideo.config;
import com.example.travelvideo.repository.ImageGenerationJobRepository;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;

@Component
public class ImageJobRecoveryInitializer implements ApplicationRunner {
    private final ImageGenerationJobRepository jobs;
    public ImageJobRecoveryInitializer(ImageGenerationJobRepository jobs) { this.jobs = jobs; }
    public void run(ApplicationArguments args) {
        for (var job : jobs.findAll()) if ("QUEUED".equals(job.getStatus()) || "RUNNING".equals(job.getStatus())) {
            job.setStatus("INTERRUPTED"); job.setMessage("后端已重启，已保存图片保留，可重试未完成图片"); jobs.save(job);
        }
    }
}
