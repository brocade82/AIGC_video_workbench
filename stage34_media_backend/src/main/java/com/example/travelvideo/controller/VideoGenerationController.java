package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.service.AssetGenerationPipelineService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * 视频生成控制器
 * 提供完整视频生成流程的REST API
 */
@RestController
@RequestMapping("/api/video")
@CrossOrigin
@Slf4j
public class VideoGenerationController {

    private final AssetGenerationPipelineService pipelineService;
    private final JobRepository jobRepository;

    public VideoGenerationController(
            AssetGenerationPipelineService pipelineService,
            JobRepository jobRepository
    ) {
        this.pipelineService = pipelineService;
        this.jobRepository = jobRepository;
    }

    /**
     * 启动完整视频生成流程
     *
     * POST /api/video/projects/{projectId}/generate
     */
    @PostMapping("/projects/{projectId}/generate")
    public Job startVideoGeneration(@PathVariable Long projectId) {
        log.info("启动完整视频生成流程，项目ID: {}", projectId);

        // 创建任务
        Job job = new Job();
        job.setProjectId(projectId);
        job.setJobType("FULL_VIDEO_GENERATION");
        job.setStatus("QUEUED");
        job.setProgress(0);
        job.setMessage("等待启动完整视频生成");
        job = jobRepository.save(job);

        // 异步启动流水线
        pipelineService.generateFullVideo(projectId, job.getId());

        return job;
    }

    /**
     * 查询视频生成任务状态
     *
     * GET /api/video/jobs/{jobId}
     */
    @GetMapping("/jobs/{jobId}")
    public Job getVideoGenerationJob(@PathVariable Long jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new RuntimeException("视频生成任务不存在: " + jobId));
    }

    /**
     * 获取生成的视频文件路径
     *
     * GET /api/video/projects/{projectId}/result
     */
    @GetMapping("/projects/{projectId}/result")
    public String getVideoResult(@PathVariable Long projectId) {
        // 查找最近完成的视频生成任务
        Job job = jobRepository.findFirstByProjectIdAndJobTypeAndStatusOrderByIdDesc(
                projectId, "FULL_VIDEO_GENERATION", "COMPLETED");

        if (job == null) {
            throw new RuntimeException("项目 " + projectId + " 没有已完成的视频生成任务");
        }

        String resultPath = job.getResultPath();
        if (resultPath == null || resultPath.trim().isEmpty()) {
            return "视频生成完成，但文件路径未记录";
        }

        // 返回文件路径（后续可改为访问URL）
        return resultPath;
    }
}