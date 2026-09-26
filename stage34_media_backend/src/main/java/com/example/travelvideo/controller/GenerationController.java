package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.service.AssetGenerationService;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class GenerationController {

    private final JobRepository jobRepository;

    private final AssetGenerationService assetGenerationService;

    public GenerationController(
            JobRepository jobRepository,
            AssetGenerationService assetGenerationService
    ) {

        this.jobRepository =
                jobRepository;

        this.assetGenerationService =
                assetGenerationService;
    }

    /**
     * 开始生成项目素材
     *
     * POST
     * /api/projects/{projectId}/generate-assets
     */
    @PostMapping(
            "/projects/{projectId}/generate-assets"
    )
    public Job generateAssets(
            @PathVariable Long projectId
    ) {

        Job job = new Job();

        job.setProjectId(projectId);

        job.setJobType(
                "ASSET_GENERATION"
        );

        job.setStatus("QUEUED");

        job.setProgress(0);

        job.setMessage(
                "等待生成素材"
        );

        job =
                jobRepository.save(job);

        assetGenerationService
                .generateAssets(
                        projectId,
                        job.getId()
                );

        return job;
    }

    /**
     * 查询任务状态
     *
     * GET
     * /api/jobs/{jobId}
     */
    @GetMapping("/jobs/{jobId}")
    public Job getJob(
            @PathVariable Long jobId
    ) {

        return jobRepository
                .findById(jobId)
                .orElseThrow(
                        () -> new RuntimeException(
                                "任务不存在"
                        )
                );
    }
}