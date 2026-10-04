package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.MiniMaxImageToVideoProvider;
import com.example.travelvideo.provider.ComfyUiImageToVideoProvider;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stage3/4 媒体链路：已选图片或本地 RAG 实拍图 -> MiniMax API 或云端 ComfyUI 图生视频
 * -> 所选配音服务 -> FFmpeg 合成。不调用文生图 API。
 */
@Service
@Slf4j
public class RealMediaGenerationService {

    private final MiniMaxImageToVideoProvider imageToVideoProvider;
    private final ComfyUiImageToVideoProvider comfyUiImageToVideoProvider;
    private final WorkbenchVoiceService voiceService;
    private final RagAssetLibraryService ragAssetLibraryService;
    private final AssetCatalogService assetCatalogService;
    private final FileValidationService fileValidationService;
    private final VideoService videoService;
    private final JobRepository jobRepository;
    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final WorkbenchMusicService musicService;

    public RealMediaGenerationService(
            MiniMaxImageToVideoProvider imageToVideoProvider,
            ComfyUiImageToVideoProvider comfyUiImageToVideoProvider,
            WorkbenchVoiceService voiceService,
            RagAssetLibraryService ragAssetLibraryService,
            AssetCatalogService assetCatalogService,
            FileValidationService fileValidationService,
            VideoService videoService,
            JobRepository jobRepository,
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository,
            WorkbenchMusicService musicService) {
        this.imageToVideoProvider = imageToVideoProvider;
        this.comfyUiImageToVideoProvider = comfyUiImageToVideoProvider;
        this.voiceService = voiceService;
        this.ragAssetLibraryService = ragAssetLibraryService;
        this.assetCatalogService = assetCatalogService;
        this.fileValidationService = fileValidationService;
        this.videoService = videoService;
        this.jobRepository = jobRepository;
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.musicService = musicService;
    }

    @Async
    public void generateFullMedia(Long projectId, Long jobId, String videoProvider) {
        generateMedia(projectId, jobId, videoProvider, null);
    }

    @Async
    public void generateStoryboardMedia(Long projectId, Long storyboardId, Long jobId, String videoProvider) {
        generateMedia(projectId, jobId, videoProvider, storyboardId);
    }

    private void generateMedia(Long projectId, Long jobId, String videoProvider, Long storyboardId) {
        boolean singleScene = storyboardId != null;
        Job job = jobRepository.findById(jobId).orElseThrow();
        try {
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new RuntimeException("项目不存在: " + projectId));
            List<Storyboard> allScenes = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
            if (allScenes.isEmpty()) {
                throw new RuntimeException("项目没有分镜，请先完成 Stage2 文案分镜生成");
            }
            List<Storyboard> scenes = singleScene
                    ? List.of(allScenes.stream().filter(scene -> storyboardId.equals(scene.getId())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("目标分镜不属于当前项目"))) : allScenes;
            voiceService.requireReady(project, scenes);

            Path base = Paths.get("data", "projects", "p" + projectId).toAbsolutePath().normalize();
            Files.createDirectories(base);
            String providerLabel = WorkbenchMediaOptionsService.MINIMAX.equals(videoProvider)
                    ? "MiniMax API" : WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)
                    ? "新 ComfyUI 实例" : "旧 ComfyUI 实例";
            update(job, 3, singleScene ? "准备当前分镜已保存的图片与配音"
                    : "Stage3/4 开始：本地 RAG 图片 + " + providerLabel + " 图生视频 + " + voiceService.label(project));

            VideoOutputSettings output = VideoOutputSettings.from(project);
            VideoOutputSettings apiFrame = new VideoOutputSettings(output.aspectRatio(), "720P", output.fitMode());
            int frameWidth = apiFrame.width(), frameHeight = apiFrame.height();
            if (WorkbenchMediaOptionsService.COMFYUI_CLOUD.equals(videoProvider)
                    || WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)) {
                var size = comfyUiImageToVideoProvider.dimensionsFor(output.aspectRatio(),
                        WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider));
                frameWidth = size.width(); frameHeight = size.height();
            }
            int total = scenes.size();
            int done = 0;
            for (Storyboard scene : scenes) {
                int scenePosition = allScenes.indexOf(scene) + 1;
                JobProgress.scene(job, scenePosition, allScenes.size(), "IMAGE");
                update(job, JobProgress.mediaPercent(done, total, 0), "正在准备分镜图片");
                scene.setImageUserSelected(StoryboardImageSelection.isUserSelected(scene));
                Path imagePath = resolveSceneImage(project, scene, base, output, frameWidth, frameHeight, singleScene);
                fileValidationService.validateImageFile(imagePath.toString());
                scene.setImagePath(imagePath.toString());
                storyboardRepository.save(scene);
                JobProgress.scene(job, scenePosition, allScenes.size(), "VOICE");
                update(job, JobProgress.mediaPercent(done, total, 0.2), "正在准备 " + voiceService.label(project) + " 配音");

                String narration = VoiceLanguage.textFor(project, scene);
                String emotion = scene.getEmotion();
                if (emotion == null || emotion.isBlank()) {
                    emotion = "温暖";
                }
                Path expectedVoice = voiceService.generatedPath(project, base, scene.getSceneNo());
                Path existingVoice = existingMediaPath(scene.getVoicePath(), 1024);
                if (voiceService.isOtherGeneratedVoice(existingVoice, expectedVoice, scene.getSceneNo())) {
                    existingVoice = null;
                }
                Path voicePath = existingVoice == null ? null
                        : usableMediaPath(existingVoice.toString(), 1024, expectedVoice);
                if (voicePath == null) {
                    voicePath = expectedVoice;
                    voiceService.generateVoice(project, narration, emotion, voicePath.toString(),
                            scene.getDuration() == null ? null : scene.getDuration().doubleValue());
                }
                fileValidationService.validateAudioFile(voicePath.toString());
                scene.setVoicePath(voicePath.toString());
                storyboardRepository.save(scene);
                JobProgress.scene(job, scenePosition, allScenes.size(), "VIDEO");
                update(job, JobProgress.mediaPercent(done, total, 0.4), "正在检查已有分镜视频");

                String fingerprint = videoFingerprint(project, videoProvider, output, scene, imagePath, frameWidth, frameHeight);
                boolean legacy = scene.getVideoFingerprint() == null && output.legacyFraming();
                String reusable = legacy || fingerprint.equals(scene.getVideoFingerprint()) ? scene.getVideoPath() : null;
                // 单镜头明确重生成，使用独立输出；失败时不会覆盖之前可用的视频。
                Path targetVideo = base.resolve("scene_" + scene.getSceneNo() + "_api_" + fingerprint.substring(0, 12)
                        + (singleScene ? "_" + java.util.UUID.randomUUID() : "") + ".mp4");
                Path videoPath = singleScene ? null : usableMediaPath(reusable, 10 * 1024, targetVideo);
                if (videoPath == null) {
                    videoPath = targetVideo;
                    update(job, JobProgress.mediaPercent(done, total, 0.4), providerLabel + " 正在生成分镜视频");
                    if (WorkbenchMediaOptionsService.MINIMAX.equals(videoProvider)) {
                        imageToVideoProvider.generate(imagePath, buildVideoPrompt(project, scene),
                                scene.getDuration(), videoPath);
                    } else if (WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)) {
                        comfyUiImageToVideoProvider.generateNew(
                                imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath, output.aspectRatio());
                    } else {
                        comfyUiImageToVideoProvider.generate(
                                imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath, output.aspectRatio());
                    }
                }
                fileValidationService.validateVideoFile(videoPath.toString());
                scene.setVideoPath(videoPath.toString());
                scene.setVideoFingerprint(fingerprint);
                storyboardRepository.save(scene);

                done++;
                JobProgress.scene(job, scenePosition, allScenes.size(), "SCENE_READY");
                update(job, JobProgress.mediaPercent(done, total, 0),
                        providerLabel + " 图生视频完成 " + done + "/" + total);
            }

            if (singleScene) {
                project.setUpdatedAt(LocalDateTime.now());
                if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
                projectRepository.save(project);
                job.setStatus("COMPLETED"); job.setProgress(100);
                job.setMessage("第 " + job.getCurrentScene() + " 个分镜视频已生成，请点击“更新成片”完成拼接");
                job.setResultPath(scenes.get(0).getVideoPath());
                jobRepository.save(job);
                return;
            }

            JobProgress.scene(job, null, total, "MUSIC");
            update(job, 80, "准备项目背景音乐");
            musicService.prepare(project, scenes, base);
            project.setStatus("MEDIA_READY");
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);

            JobProgress.scene(job, null, total, "VALIDATE");
            update(job, 85, "API 视频片段完成，正在合并配音与字幕");
            videoService.render(projectId, jobId);
        } catch (Exception e) {
            log.error("Stage3/4 API 媒体生成失败 projectId={}", projectId, e);
            job.setStatus("FAILED");
            String errorMessage = e.getMessage() == null
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            job.setMessage((singleScene ? "当前分镜视频生成失败: " : "API 素材生成失败: ") + abbreviate(errorMessage, 180));
            job.setErrorMessage(errorMessage);
            jobRepository.save(job);
        }
    }

    private String abbreviate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 3) + "...";
    }

    private Path resolveSceneImage(Project project, Storyboard scene, Path base, VideoOutputSettings output, int width, int height, boolean requireSavedImage) throws Exception {
        Path target = base.resolve("scene_" + scene.getSceneNo() + ".png");
        String sourcePath = scene.getImageSourcePath();
        Path selected = existingMediaPath(sourcePath == null || sourcePath.isBlank() ? scene.getImagePath() : sourcePath, 1024);
        if (selected != null) {
            if (selected.equals(target)) {
                Path original = base.resolve("scene_" + scene.getSceneNo() + "_source.png");
                Files.copy(selected, original, StandardCopyOption.REPLACE_EXISTING);
                selected = original;
            }
            scene.setImageSourcePath(selected.toString());
            ImageFrameWriter.write(selected, target, width, height, output.fitMode());
            log.info("分镜 {} 使用已选本地图片：{}", scene.getSceneNo(), selected);
            return target;
        }
        if (requireSavedImage || scene.isImageUserSelected()) {
            throw new IOException("分镜 " + scene.getSceneNo() + " 已选图片缺失或不可用，请重新选用素材库图片");
        }

        String key = project.getScenicSpot() == null || project.getScenicSpot().isBlank()
                ? project.getCity() : project.getScenicSpot();
        List<Map<String, Object>> items = ragAssetLibraryService.list("scenic", key, "", 80);
        if (items.isEmpty()) {
            items = ragAssetLibraryService.list("", key, "", 80);
        }
        if (items.isEmpty()) {
            throw new IOException("分镜 " + scene.getSceneNo()
                    + " 没有已选图片，本地 RAG 素材库也未检索到图片");
        }

        String matchText = buildImageMatchText(project, scene);
        int sceneNo = scene.getSceneNo() == null ? 1 : scene.getSceneNo();
        int start = Math.floorMod(Objects.hash(sceneNo, matchText), items.size());
        for (int offset = 0; offset < items.size(); offset++) {
            int index = (start + offset) % items.size();
            String relative = String.valueOf(items.get(index).get("relativePath"));
            Path source = ragAssetLibraryService.resolveAsset(relative);
            try {
                ImageFrameWriter.write(source, target, width, height, output.fitMode());
                scene.setImageSourcePath(source.toString());
                scene.setImageOrigin("REAL");
                scene.setSourceAssetKey("rag:" + relative);
                assetCatalogService.markRagUsed(relative);
                log.info("分镜 {} 从本地 RAG 素材库选图：{}", scene.getSceneNo(), relative);
                return target;
            } catch (IOException e) {
                log.warn("跳过无法读取的本地 RAG 图片 {}：{}", relative, e.getMessage());
            }
        }
        throw new IOException("分镜 " + scene.getSceneNo() + " 检索到的本地 RAG 图片均无法读取");
    }

    private String videoFingerprint(Project project, String provider, VideoOutputSettings output, Storyboard scene,
                                    Path frame, int width, int height) throws Exception {
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        String spec = provider + "|" + output.aspectRatio() + "|" + output.fitMode() + "|" + width + "x" + height
                + "|" + scene.getDuration() + "|" + buildVideoPrompt(project, scene);
        digest.update(spec.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update(Files.readAllBytes(frame));
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private Path existingMediaPath(String value, long minBytes) throws Exception {
        if (value == null || value.isBlank()) return null;
        Path original = Paths.get(value).toAbsolutePath().normalize();
        if (!Files.isRegularFile(original) || Files.size(original) < minBytes) return null;
        return original;
    }

    private Path usableMediaPath(String value, long minBytes, Path localTarget) throws Exception {
        Path original = existingMediaPath(value, minBytes);
        if (original == null) return null;
        if (original.equals(localTarget)) return original;
        // 数据库中可能仍保存备份目录的绝对路径，先复制到当前工作副本。
        Files.createDirectories(localTarget.getParent());
        Files.copy(original, localTarget, StandardCopyOption.REPLACE_EXISTING);
        return localTarget;
    }

    private String buildImageMatchText(Project project, Storyboard scene) {
        String copywriting = scene.getCopywriting();
        String visualPrompt = scene.getVisualPrompt();
        if ((copywriting == null || copywriting.isBlank())
                && (visualPrompt == null || visualPrompt.isBlank())) {
            return project.getTitle();
        }
        if (copywriting == null || copywriting.isBlank()) return visualPrompt;
        if (visualPrompt == null || visualPrompt.isBlank()) return copywriting;
        return copywriting + " " + visualPrompt;
    }

    private String buildVideoPrompt(Project project, Storyboard scene) {
        String visual = scene.getVisualPrompt();
        String sceneType = scene.getSceneType() == null ? "中景" : scene.getSceneType();
        String movement = scene.getCameraMovement() == null || scene.getCameraMovement().isBlank() ? "自然运镜" : scene.getCameraMovement();
        if (visual == null || visual.isBlank()) {
            visual = project.getTitle();
        }
        String explicit = scene.getGenerationPrompt() == null ? "" : scene.getGenerationPrompt().trim();
        String role = scene.getShotType() == null ? "正片" : scene.getShotType();
        return (explicit.isBlank() ? "" : explicit + "\n") + "镜头类型：" + role + "。" + visual + "。" + sceneType + "，" + movement + "，" + VideoOutputSettings.from(project).framingPrompt()
                + "，镜头运动自然，主体稳定，画面真实流畅，电影感，无文字，无水印。";
    }

    private void update(Job job, int progress, String message) {
        job.setStatus("RUNNING");
        job.setProgress(Math.max(0, Math.min(100, progress)));
        job.setMessage(message);
        jobRepository.save(job);
    }
}
