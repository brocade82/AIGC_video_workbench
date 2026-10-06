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
    private final FfmpegLocatorService ffmpegLocatorService;
    private final FfmpegMediaProbeService mediaProbeService;
    private final NarrationPreflightService narrationPreflightService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GenerationArchiveService generationArchive;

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
            WorkbenchMusicService musicService,
            FfmpegLocatorService ffmpegLocatorService,
            FfmpegMediaProbeService mediaProbeService,
            NarrationPreflightService narrationPreflightService) {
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
        this.ffmpegLocatorService = ffmpegLocatorService;
        this.mediaProbeService = mediaProbeService;
        this.narrationPreflightService = narrationPreflightService;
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
            boolean comfyVideo = isComfyVideo(videoProvider);
            String ffmpeg = comfyVideo ? ffmpegLocatorService.findFfmpeg() : null;
            if (comfyVideo) {
                if (ffmpeg == null) throw new IOException("FFmpeg 不可用，无法校验 ComfyUI 视频分辨率");
                var size = comfyUiImageToVideoProvider.dimensionsFor(output,
                        WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider));
                frameWidth = size.width(); frameHeight = size.height();
            }
            int total = scenes.size();
            int done = 0;
            Map<Storyboard, Path> preparedImages = new java.util.LinkedHashMap<>();
            for (Storyboard scene : scenes) {
                int scenePosition = allScenes.indexOf(scene) + 1;
                JobProgress.scene(job, scenePosition, allScenes.size(), "IMAGE");
                update(job, 5 + (int) (20.0 * done / total), "正在准备分镜图片");
                scene.setImageUserSelected(StoryboardImageSelection.isUserSelected(scene));
                Path imagePath = resolveSceneImage(project, scene, base, output, frameWidth, frameHeight, singleScene);
                fileValidationService.validateImageFile(imagePath.toString());
                scene.setImagePath(imagePath.toString());
                preparedImages.put(scene, imagePath);
                storyboardRepository.save(scene);
                JobProgress.scene(job, scenePosition, allScenes.size(), "VOICE");
                update(job, 5 + (int) (20.0 * (done + 0.4) / total), "正在准备 " + voiceService.label(project) + " 配音");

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
                try (var trace = GenerationInputRecorder.open(generationArchive, projectId, scene.getId(),
                        scene.getSceneNo(), jobId, "VOICE", project.getVoiceProvider(),
                        Map.of("text", narration, "emotion", emotion, "language", VoiceLanguage.forProject(project)))) {
                    if (voicePath == null) {
                        voicePath = expectedVoice;
                        voiceService.generateVoice(project, narration, emotion, voicePath.toString(),
                                scene.getDuration() == null ? null : scene.getDuration().doubleValue());
                        fileValidationService.validateAudioFile(voicePath.toString());
                        trace.complete(voicePath.toString());
                    } else {
                        fileValidationService.validateAudioFile(voicePath.toString());
                        trace.reused(voicePath.toString());
                    }
                }
                scene.setVoicePath(voicePath.toString());
                storyboardRepository.save(scene);
                done++;
            }

            JobProgress.scene(job, null, allScenes.size(), "TIMING");
            update(job, 25, "正在检查实际配音时长并协调镜头预算");
            narrationPreflightService.check(project, scenes, !singleScene);
            done = 0;
            for (Storyboard scene : scenes) {
                int scenePosition = allScenes.indexOf(scene) + 1;
                Path imagePath = preparedImages.get(scene);
                JobProgress.scene(job, scenePosition, allScenes.size(), "VIDEO");
                update(job, 25 + (int) (55.0 * done / total), "正在检查已有分镜视频");

                String fingerprint = videoFingerprint(project, videoProvider, output, scene, imagePath, frameWidth, frameHeight);
                // 片头片尾的设计规则已更新，不复用没有规则指纹的旧素材。
                boolean legacy = scene.getVideoFingerprint() == null && output.legacyFraming()
                        && VideoGenerationSettings.from(project).isDefault()
                        && !TitleCardPromptPolicy.isTitleCard(scene.getShotType());
                String reusable = legacy || fingerprint.equals(scene.getVideoFingerprint()) ? scene.getVideoPath() : null;
                if (comfyVideo && !matchesOutput(existingMediaPath(reusable, 10 * 1024), output, ffmpeg)) reusable = null;
                // 单镜头明确重生成，使用独立输出；失败时不会覆盖之前可用的视频。
                Path targetVideo = base.resolve("scene_" + scene.getSceneNo() + "_api_" + fingerprint.substring(0, 12)
                        + (singleScene ? "_" + java.util.UUID.randomUUID() : "") + ".mp4");
                Path videoPath = singleScene ? null : usableMediaPath(reusable, 10 * 1024, targetVideo);
                try (var trace = GenerationInputRecorder.open(generationArchive, projectId, scene.getId(),
                        scene.getSceneNo(), jobId, "VIDEO", videoProvider,
                        videoBasis(project, scene, imagePath, fingerprint))) {
                  if (videoPath == null) {
                    videoPath = targetVideo;
                    update(job, 25 + (int) (55.0 * done / total), providerLabel + " 正在生成分镜视频"
                            + (comfyVideo ? "（" + output.canvasSize() + "）" : ""));
                    if (WorkbenchMediaOptionsService.MINIMAX.equals(videoProvider)) {
                        imageToVideoProvider.generate(imagePath, buildVideoPrompt(project, scene),
                                scene.getDuration(), videoPath);
                    } else if (WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)) {
                        if (VideoGenerationSettings.from(project).isDefault()) {
                            comfyUiImageToVideoProvider.generateNew(imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath, output);
                        } else comfyUiImageToVideoProvider.generateConfigured(imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath,
                                output, true, VideoGenerationSettings.from(project));
                    } else {
                        if (VideoGenerationSettings.from(project).isDefault()) {
                            comfyUiImageToVideoProvider.generate(imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath, output);
                        } else comfyUiImageToVideoProvider.generateConfigured(imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath,
                                output, false, VideoGenerationSettings.from(project));
                    }
                    fileValidationService.validateVideoFile(videoPath.toString());
                    if (comfyVideo) requireOutput(videoPath, output, ffmpeg);
                    trace.complete(videoPath.toString());
                  } else {
                    fileValidationService.validateVideoFile(videoPath.toString());
                    if (comfyVideo) requireOutput(videoPath, output, ffmpeg);
                    trace.reused(videoPath.toString());
                  }
                }
                scene.setVideoPath(videoPath.toString());
                scene.setVideoFingerprint(fingerprint);
                storyboardRepository.save(scene);

                done++;
                JobProgress.scene(job, scenePosition, allScenes.size(), "SCENE_READY");
                update(job, 25 + (int) (55.0 * done / total),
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
            musicService.prepare(project, scenes, base, jobId);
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
        if (isComfyVideo(provider)) spec += "|comfy-native-output-v1|" + output.canvasSize();
        if (isComfyVideo(provider) && !VideoGenerationSettings.from(project).isDefault())
            spec += "|technical-v1|" + VideoGenerationSettings.from(project);
        if (TitleCardPromptPolicy.isTitleCard(scene.getShotType())) spec += "|" + TitleCardPromptPolicy.CACHE_VERSION;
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

    private boolean isComfyVideo(String provider) {
        return WorkbenchMediaOptionsService.COMFYUI_CLOUD.equals(provider)
                || WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(provider);
    }

    private boolean matchesOutput(Path video, VideoOutputSettings output, String ffmpeg) {
        if (video == null) return false;
        try {
            requireOutput(video, output, ffmpeg);
            return true;
        } catch (IOException e) {
            log.info("已有 ComfyUI 片段需要重新生成：{}", e.getMessage());
            return false;
        }
    }

    private void requireOutput(Path video, VideoOutputSettings output, String ffmpeg) throws IOException {
        var info = mediaProbeService.probe(ffmpeg, video);
        if (!info.hasVideo() || info.width() != output.width() || info.height() != output.height()) {
            throw new IOException("ComfyUI 视频分辨率不符：要求 " + output.canvasSize() + "，实际 "
                    + info.width() + "x" + info.height() + "；请检查云端工作流尺寸，不能用低分辨率片段代替所选画质");
        }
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

    private Map<String, Object> videoBasis(Project project, Storyboard scene, Path imagePath, String fingerprint) {
        Map<String, Object> basis = new java.util.LinkedHashMap<>();
        basis.put("generationPrompt", scene.getGenerationPrompt());
        basis.put("visualDescription", scene.getVisualPrompt());
        basis.put("cameraMovement", scene.getCameraMovement());
        basis.put("imagePath", imagePath.toString());
        basis.put("imageSourcePath", scene.getImageSourcePath());
        basis.put("sourceAssetKey", scene.getSourceAssetKey());
        basis.put("imageOrigin", scene.getImageOrigin());
        basis.put("videoFingerprint", fingerprint);
        basis.put("output", VideoOutputSettings.from(project));
        basis.put("technical", VideoGenerationSettings.from(project));
        return basis;
    }

    private String buildVideoPrompt(Project project, Storyboard scene) {
        if (TitleCardPromptPolicy.isTitleCard(scene.getShotType())) {
            String sceneType = TitleCardPromptPolicy.cleanCardDescription(scene.getSceneType());
            String movement = TitleCardPromptPolicy.cleanCardDescription(scene.getCameraMovement());
            String title = scene.getCopywriting();
            if (title == null || title.isBlank()) title = scene.getNarration();
            if (title == null || title.isBlank()) title = project.getTitle();
            // 合并后统一校正引用的主标题，避免中文画面描述保留另一组旧标题。
            String description = (scene.getGenerationPrompt() == null ? "" : scene.getGenerationPrompt())
                    + "\n" + (scene.getVisualPrompt() == null ? "" : scene.getVisualPrompt());
            return TitleCardPromptPolicy.generationPrompt(description, scene.getShotType(), title)
                    + "\n" + sceneType + "，" + movement + "，"
                    + VideoOutputSettings.from(project).framingPrompt()
                    + "，镜头运动自然，主体稳定，电影感，大幅毛笔书法主标题与景物协调构图，字色与背景对比清晰，"
                    + "长标题保持大字分行排版，只呈现一组主标题，底边干净。";
        }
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
