package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.ImageProvider;
import com.example.travelvideo.provider.MusicProvider;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import com.example.travelvideo.service.FileValidationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.nio.file.Paths;
import java.util.List;

/**
 * 资产生成流水线服务
 * 协调完整视频生成流程：文案/分镜 → 图片 → AI配音 → 背景音乐 → FFmpeg → MP4
 */
@Service
@Slf4j
public class AssetGenerationPipelineService {

    private final AssetGenerationService assetGenerationService;
    private final VideoService videoService;
    private final ImageProvider imageProvider;
    private final WorkbenchVoiceService voiceService;
    private final MusicProvider musicProvider;
    private final FileValidationService fileValidationService;
    private final JobRepository jobRepository;
    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;

    public AssetGenerationPipelineService(
            AssetGenerationService assetGenerationService,
            VideoService videoService,
            @Qualifier("baiduImageProvider") ImageProvider imageProvider,
            WorkbenchVoiceService voiceService,
            @Qualifier("musicGenMusicProvider") MusicProvider musicProvider,
            FileValidationService fileValidationService,
            JobRepository jobRepository,
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository
    ) {
        this.assetGenerationService = assetGenerationService;
        this.videoService = videoService;
        this.imageProvider = imageProvider;
        this.voiceService = voiceService;
        this.musicProvider = musicProvider;
        this.fileValidationService = fileValidationService;
        this.jobRepository = jobRepository;
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
    }

    /**
     * 启动完整视频生成流程
     *
     * @param projectId 项目ID
     * @param jobId 任务ID
     */
    @Async
    @Transactional
    public void generateFullVideo(Long projectId, Long jobId) {
        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + jobId));

        try {
            // 更新任务状态
            job.setStatus("RUNNING");
            job.setProgress(5);
            job.setMessage("开始完整视频生成流程");
            jobRepository.save(job);

            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new RuntimeException("项目不存在: " + projectId));

            // =========================
            // 步骤1: 生成文案和分镜
            // =========================
            updateJob(job, 10, "生成文案和分镜");
            log.info("项目 {} 开始生成文案分镜", projectId);

            // 调用现有的AssetGenerationService生成文案分镜
            assetGenerationService.generateAssets(projectId, jobId);

            // 重新加载任务（因为AssetGenerationService可能已更新）
            job = jobRepository.findById(jobId).orElseThrow();
            if ("FAILED".equals(job.getStatus())) {
                log.error("文案分镜生成失败，停止流程");
                return;
            }

            // =========================
            // 步骤2: 生成分镜图片
            // =========================
            updateJob(job, 30, "生成分镜图片");
            log.info("项目 {} 开始生成分镜图片", projectId);

            List<Storyboard> storyboards = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
            int totalScenes = storyboards.size();
            int completedScenes = 0;

            for (Storyboard storyboard : storyboards) {
                String visualPrompt = storyboard.getVisualPrompt();
                String copywriting = storyboard.getCopywriting();
                if (copywriting != null && !copywriting.isBlank()) {
                    visualPrompt = visualPrompt == null || visualPrompt.isBlank()
                            ? copywriting
                            : "镜头文案：" + copywriting + "\n画面描述：" + visualPrompt;
                } else if (visualPrompt == null || visualPrompt.trim().isEmpty()) {
                    visualPrompt = storyboard.getNarration(); // 兼容旧分镜
                }

                // 生成图片文件路径
                String imageDir = "./data/images/project_" + projectId;
                String imagePath = Paths.get(imageDir, "scene_" + storyboard.getSceneNo() + ".png").toString();

                try {
                    // 调用真实AI图片生成器
                    String generatedPath = imageProvider.generate(visualPrompt, imagePath);

                    // 验证生成的图片文件
                    fileValidationService.validateImageFile(generatedPath);

                    storyboard.setImagePath(generatedPath);
                    storyboardRepository.save(storyboard);

                    completedScenes++;
                    int progress = 30 + (int)(40.0 * completedScenes / totalScenes);
                    updateJob(job, progress, "图片生成中: " + completedScenes + "/" + totalScenes);

                    log.info("分镜 {} 图片生成完成: {}", storyboard.getSceneNo(), generatedPath);
                } catch (Exception e) {
                    log.error("分镜 {} 图片生成失败", storyboard.getSceneNo(), e);
                    throw new RuntimeException("分镜 " + storyboard.getSceneNo() + " 图片生成失败: " + e.getMessage(), e);
                }
            }

            // =========================
            // 步骤3: 生成配音
            // =========================
            updateJob(job, 70, "生成配音");
            log.info("项目 {} 开始生成配音", projectId);

            completedScenes = 0;
            for (Storyboard storyboard : storyboards) {
                String narration = storyboard.getNarration();
                if (narration == null || narration.trim().isEmpty()) {
                    narration = "配音文本";
                }

                String emotion = storyboard.getEmotion();
                if (emotion == null || emotion.trim().isEmpty()) {
                    emotion = "neutral";
                }

                String audioDir = "./data/audio/project_" + projectId;
                String voicePath = voiceService.generatedPath(
                        project, Paths.get(audioDir), storyboard.getSceneNo()).toString();

                try {
                    String generatedPath = voiceService.generateVoice(project, narration, emotion,
                            voicePath, storyboard.getDuration() == null
                                    ? null : storyboard.getDuration().doubleValue());

                    // 验证生成的音频文件
                    fileValidationService.validateAudioFile(generatedPath);

                    storyboard.setVoicePath(generatedPath);
                    storyboardRepository.save(storyboard);

                    completedScenes++;
                    int progress = 70 + (int)(15.0 * completedScenes / totalScenes);
                    updateJob(job, progress, "配音生成中: " + completedScenes + "/" + totalScenes);

                    log.info("分镜 {} 配音生成完成: {}", storyboard.getSceneNo(), generatedPath);
                } catch (Exception e) {
                    log.error("分镜 {} 配音生成失败", storyboard.getSceneNo(), e);
                    throw new RuntimeException("分镜 " + storyboard.getSceneNo() + " 配音生成失败: " + e.getMessage(), e);
                }
            }

            // =========================
            // 步骤4: 生成背景音乐
            // =========================
            updateJob(job, 85, "生成背景音乐");
            log.info("项目 {} 开始生成背景音乐", projectId);

            // 为整个视频生成一段背景音乐
            String musicDir = "./data/music/project_" + projectId;
            String musicPath = Paths.get(musicDir, "background_music.wav").toString();

            // 计算视频总时长（秒），MusicGen 免费版最长 15 秒
            int totalDuration = storyboards.stream()
                    .mapToInt(Storyboard::getDuration)
                    .sum();
            int musicDuration = Math.min(totalDuration, 15);

            try {
                String generatedPath = musicProvider.generateMusic("inspiring", musicDuration, musicPath);

                // 验证生成的音乐文件
                fileValidationService.validateAudioFile(generatedPath);

                // 为所有分镜设置相同的背景音乐路径
                for (Storyboard storyboard : storyboards) {
                    storyboard.setMusicPath(generatedPath);
                }
                storyboardRepository.saveAll(storyboards);

                updateJob(job, 90, "背景音乐生成完成");
                log.info("背景音乐生成完成: {}", generatedPath);
            } catch (Exception e) {
                log.error("背景音乐生成失败", e);
                throw new RuntimeException("背景音乐生成失败: " + e.getMessage(), e);
            }

            // =========================
            // 步骤5: 视频合成
            // =========================
            updateJob(job, 95, "视频合成中");
            log.info("项目 {} 开始视频合成", projectId);

            // 调用VideoService进行视频合成
            videoService.render(projectId, jobId);

            // 检查最终状态
            job = jobRepository.findById(jobId).orElseThrow();
            if ("COMPLETED".equals(job.getStatus())) {
                updateJob(job, 100, "视频生成完成");
                log.info("项目 {} 完整视频生成完成", projectId);
            } else {
                log.error("项目 {} 视频合成失败，最终状态: {}", projectId, job.getStatus());
            }

        } catch (Exception e) {
            log.error("项目 {} 完整视频生成流程失败", projectId, e);

            job.setStatus("FAILED");
            job.setMessage("完整视频生成失败: " + e.getMessage());
            job.setErrorMessage(e.getMessage());
            jobRepository.save(job);
        }
    }

    /**
     * 更新任务进度
     */
    private void updateJob(Job job, int progress, String message) {
        job.setProgress(progress);
        job.setMessage(message);
        jobRepository.save(job);
    }
}
