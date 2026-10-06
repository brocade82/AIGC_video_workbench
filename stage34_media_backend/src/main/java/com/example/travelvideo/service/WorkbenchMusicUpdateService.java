package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

/** 已有项目仅更新音乐并合成，不进入图片、视频和配音生成流程。 */
@Slf4j
@Service
public class WorkbenchMusicUpdateService {
    private final ProjectRepository projects;
    private final StoryboardRepository storyboards;
    private final JobRepository jobs;
    private final WorkbenchMusicService music;
    private final WorkbenchProjectService projectService;
    private final WorkbenchMediaOptionsService options;
    private final VideoService video;

    public WorkbenchMusicUpdateService(ProjectRepository projects, StoryboardRepository storyboards,
            JobRepository jobs, WorkbenchMusicService music, WorkbenchProjectService projectService,
            WorkbenchMediaOptionsService options, VideoService video) {
        this.projects = projects;
        this.storyboards = storyboards;
        this.jobs = jobs;
        this.music = music;
        this.projectService = projectService;
        this.options = options;
        this.video = video;
    }

    @Async
    public void update(Long projectId, Long jobId, String provider, String prompt) {
        Job job = jobs.findById(jobId).orElseThrow();
        try {
            var project = projects.findById(projectId).orElseThrow();
            options.validateMusic(provider);
            projectService.requireExistingMedia(projectId, options.isGeneratedVideo(project.getVideoProvider()));
            var shots = storyboards.findByProjectIdOrderBySceneNo(projectId);
            job.setStatus("RUNNING");
            job.setProgress(5);
            JobProgress.scene(job, null, shots.size(), "MUSIC");
            job.setMessage("none".equals(provider) ? "关闭额外背景音乐，准备合成" : "正在更新背景音乐，复用现有分镜视频和配音");
            jobs.save(job);
            music.replace(project, shots, Path.of("data", "projects", "p" + projectId), provider, prompt, jobId);
            job.setProgress(80);
            JobProgress.scene(job, null, shots.size(), "COMPOSE");
            job.setMessage("配乐已更新，正在使用现有素材合成成片");
            jobs.save(job);
            // VideoService 接管同一个任务；合成失败仍保留之前已发布的成片。
            video.render(projectId, jobId);
        } catch (Exception e) {
            log.error("更新项目 {} 的配乐失败，任务 {}", projectId, jobId, e);
            job.setStatus("FAILED");
            job.setMessage("背景音乐更新失败: " + e.getMessage());
            job.setErrorMessage(e.getMessage());
            jobs.save(job);
        }
    }
}
