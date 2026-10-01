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

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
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
        Job job = jobRepository.findById(jobId).orElseThrow();
        try {
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new RuntimeException("项目不存在: " + projectId));
            List<Storyboard> scenes = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
            if (scenes.isEmpty()) {
                throw new RuntimeException("项目没有分镜，请先完成 Stage2 文案分镜生成");
            }

            Path base = Paths.get("data", "projects", "p" + projectId).toAbsolutePath().normalize();
            Files.createDirectories(base);
            String providerLabel = WorkbenchMediaOptionsService.MINIMAX.equals(videoProvider)
                    ? "MiniMax API" : WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)
                    ? "新 ComfyUI 实例" : "旧 ComfyUI 实例";
            update(job, 3, "Stage3/4 开始：本地 RAG 图片 + " + providerLabel
                    + " 图生视频 + " + voiceService.label(project));

            int total = scenes.size();
            int done = 0;
            for (Storyboard scene : scenes) {
                scene.setImageUserSelected(StoryboardImageSelection.isUserSelected(scene));
                Path imagePath = resolveSceneImage(project, scene, base);
                fileValidationService.validateImageFile(imagePath.toString());
                scene.setImagePath(imagePath.toString());
                storyboardRepository.save(scene);
                update(job, progress(done, total, 5, 20),
                        "本地图片准备完成 " + (done + 1) + "/" + total);

                String narration = scene.getNarration();
                if (narration == null || narration.isBlank()) {
                    narration = project.getTitle();
                }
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
                update(job, progress(done, total, 20, 40),
                        voiceService.label(project) + " 配音完成 " + (done + 1) + "/" + total);

                Path videoPath = usableMediaPath(scene.getVideoPath(), 10 * 1024,
                        base.resolve("scene_" + scene.getSceneNo() + "_api.mp4"));
                if (videoPath == null) {
                    videoPath = base.resolve("scene_" + scene.getSceneNo() + "_api.mp4");
                    if (WorkbenchMediaOptionsService.MINIMAX.equals(videoProvider)) {
                        imageToVideoProvider.generate(imagePath, buildVideoPrompt(project, scene),
                                scene.getDuration(), videoPath);
                    } else if (WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW.equals(videoProvider)) {
                        comfyUiImageToVideoProvider.generateNew(
                                imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath);
                    } else {
                        comfyUiImageToVideoProvider.generate(
                                imagePath, buildVideoPrompt(project, scene), scene.getDuration(), videoPath);
                    }
                }
                fileValidationService.validateVideoFile(videoPath.toString());
                scene.setVideoPath(videoPath.toString());
                storyboardRepository.save(scene);

                done++;
                update(job, progress(done, total, 40, 90),
                        providerLabel + " 图生视频完成 " + done + "/" + total);
            }

            update(job, 90, "准备项目背景音乐");
            musicService.prepare(project, scenes, base);
            project.setStatus("MEDIA_READY");
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);

            update(job, 92, "API 视频片段完成，正在合并配音与字幕");
            videoService.render(projectId, jobId);
        } catch (Exception e) {
            log.error("Stage3/4 API 媒体生成失败 projectId={}", projectId, e);
            job.setStatus("FAILED");
            String errorMessage = e.getMessage() == null
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            job.setMessage("API 素材生成失败: " + abbreviate(errorMessage, 180));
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

    private Path resolveSceneImage(Project project, Storyboard scene, Path base) throws Exception {
        Path target = base.resolve("scene_" + scene.getSceneNo() + ".png");
        Path selected = existingMediaPath(scene.getImagePath(), 1024);
        if (selected != null) {
            writeVideoFrame(selected, target);
            log.info("分镜 {} 使用已选本地图片：{}", scene.getSceneNo(), selected);
            return target;
        }
        if (scene.isImageUserSelected()) {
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
                writeVideoFrame(source, target);
                assetCatalogService.markRagUsed(relative);
                log.info("分镜 {} 从本地 RAG 素材库选图：{}", scene.getSceneNo(), relative);
                return target;
            } catch (IOException e) {
                log.warn("跳过无法读取的本地 RAG 图片 {}：{}", relative, e.getMessage());
            }
        }
        throw new IOException("分镜 " + scene.getSceneNo() + " 检索到的本地 RAG 图片均无法读取");
    }

    private void writeVideoFrame(Path source, Path target) throws IOException {
        BufferedImage original = ImageIO.read(source.toFile());
        if (original == null) {
            throw new IOException("不支持或已损坏的图片：" + source);
        }
        BufferedImage cover = new BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = cover.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale = Math.max(1280.0 / original.getWidth(), 720.0 / original.getHeight());
            int width = (int) Math.round(original.getWidth() * scale);
            int height = (int) Math.round(original.getHeight() * scale);
            int x = (1280 - width) / 2;
            int y = (720 - height) / 2;
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, 1280, 720);
            graphics.drawImage(original, x, y, width, height, null);
        } finally {
            graphics.dispose();
        }
        Files.createDirectories(target.getParent());
        if (!ImageIO.write(cover, "png", target.toFile())) {
            throw new IOException("图片转换为 PNG 失败：" + source);
        }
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

    private int progress(int done, int total, int start, int end) {
        if (total <= 0) return start;
        return start + (int) ((end - start) * ((double) done / total));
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
        String transition = scene.getTransition() == null ? "自然运镜" : scene.getTransition();
        if (visual == null || visual.isBlank()) {
            visual = project.getTitle();
        }
        return visual + "。" + sceneType + "，" + transition
                + "，镜头运动自然，主体稳定，画面真实流畅，电影感，无文字，无水印。";
    }

    private void update(Job job, int progress, String message) {
        job.setStatus("RUNNING");
        job.setProgress(Math.max(0, Math.min(100, progress)));
        job.setMessage(message);
        jobRepository.save(job);
    }
}
