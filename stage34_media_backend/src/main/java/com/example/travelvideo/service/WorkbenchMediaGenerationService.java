package com.example.travelvideo.service;

import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工作台演示素材生成：本地画面、配音、配乐，并自动写入隐形溯源水印。
 */
@Service
@Slf4j
public class WorkbenchMediaGenerationService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GenerationArchiveService generationArchive;

    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final JobRepository jobRepository;
    private final ComplianceRecordRepository complianceRecordRepository;
    private final DemoMediaProvider demoMediaProvider;
    private final CopyrightWatermarkService watermarkService;
    private final RagAssetLibraryService ragAssetLibraryService;
    private final AssetCatalogService assetCatalogService;
    private final VideoService videoService;
    private final WorkbenchVoiceService voiceService;
    private final WorkbenchMusicService musicService;

    public WorkbenchMediaGenerationService(
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository,
            JobRepository jobRepository,
            ComplianceRecordRepository complianceRecordRepository,
            DemoMediaProvider demoMediaProvider,
            CopyrightWatermarkService watermarkService,
            RagAssetLibraryService ragAssetLibraryService,
            AssetCatalogService assetCatalogService,
            VideoService videoService,
            WorkbenchVoiceService voiceService,
            WorkbenchMusicService musicService) {
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.jobRepository = jobRepository;
        this.complianceRecordRepository = complianceRecordRepository;
        this.demoMediaProvider = demoMediaProvider;
        this.watermarkService = watermarkService;
        this.ragAssetLibraryService = ragAssetLibraryService;
        this.assetCatalogService = assetCatalogService;
        this.videoService = videoService;
        this.voiceService = voiceService;
        this.musicService = musicService;
    }

    @Async
    public void generateForProject(Long projectId, Long jobId) {
        Job job = jobRepository.findById(jobId).orElseThrow();
        try {
            job.setStatus("RUNNING");
            job.setProgress(3);
            job.setMessage("开始生成素材：本地图片与配音");
            jobRepository.save(job);

            Project project = projectRepository.findById(projectId).orElseThrow();
            job.setMessage("开始生成素材：本地图片 + " + voiceService.label(project));
            jobRepository.save(job);
            List<Storyboard> scenes = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
            if (scenes.isEmpty()) {
                throw new IllegalArgumentException("项目还没有分镜");
            }
            voiceService.requireReady(project, scenes);

            Path base = Paths.get("data", "projects", "p" + projectId).toAbsolutePath().normalize();
            Files.createDirectories(base);
            VideoOutputSettings output = VideoOutputSettings.from(project);
            int done = 0;
            for (Storyboard scene : scenes) {
                JobProgress.scene(job, done + 1, scenes.size(), "IMAGE");
                job.setProgress(JobProgress.mediaPercent(done, scenes.size(), 0));
                job.setMessage("正在准备分镜图片");
                jobRepository.save(job);
                scene.setImageUserSelected(StoryboardImageSelection.isUserSelected(scene));
                String prompt = buildImagePrompt(project, scene);
                String sourcePath = scene.getImageSourcePath();
                Path existingImage = usableMediaPath(sourcePath == null || sourcePath.isBlank() ? scene.getImagePath() : sourcePath);
                if (scene.isImageUserSelected() && existingImage == null) {
                    throw new IllegalArgumentException("分镜 " + scene.getSceneNo()
                            + " 已选图片缺失或不可用，请重新选用素材库图片");
                }
                Path imagePath;
                if (existingImage != null) {
                    imagePath = base.resolve("scene_" + scene.getSceneNo() + ".png");
                    if (existingImage.equals(imagePath)) {
                        Path original = base.resolve("scene_" + scene.getSceneNo() + "_source.png");
                        Files.copy(existingImage, original, StandardCopyOption.REPLACE_EXISTING);
                        existingImage = original;
                    }
                    scene.setImageSourcePath(existingImage.toString());
                    ImageFrameWriter.write(existingImage, imagePath, output.width(), output.height(), output.fitMode());
                    log.info("保留分镜 {} 已替换画面: {}", scene.getSceneNo(), imagePath);
                } else {
                    imagePath = base.resolve("scene_" + scene.getSceneNo() + ".png");
                    if (!writeLibraryImage(project, scene, imagePath)) {
                        Path original = base.resolve("scene_" + scene.getSceneNo() + "_demo_source.png");
                        demoMediaProvider.generateImage(prompt, original.toString());
                        scene.setImageOrigin("AI");
                        scene.setSourceAssetKey(null);
                        scene.setImageSourcePath(original.toString());
                        ImageFrameWriter.write(original, imagePath, output.width(), output.height(), output.fitMode());
                    }
                }
                applyWatermark(imagePath.toFile(), project, scene.getSceneNo());

                JobProgress.scene(job, done + 1, scenes.size(), "VOICE");
                job.setProgress(JobProgress.mediaPercent(done, scenes.size(), 0.35));
                job.setMessage("正在准备 " + voiceService.label(project) + " 配音");
                jobRepository.save(job);

                String narration = VoiceLanguage.textFor(project, scene);
                String emotion = scene.getEmotion() == null ? "温暖" : scene.getEmotion();
                Path existingVoice = usableMediaPath(scene.getVoicePath());
                Path expectedVoice = voiceService.generatedPath(project, base, scene.getSceneNo());
                if (voiceService.isOtherGeneratedVoice(existingVoice, expectedVoice, scene.getSceneNo())) {
                    existingVoice = null;
                }
                Path voicePath;
                try (var trace = GenerationInputRecorder.open(generationArchive, projectId, scene.getId(),
                        scene.getSceneNo(), jobId, "VOICE", project.getVoiceProvider(),
                        java.util.Map.of("text", narration, "emotion", emotion, "language", VoiceLanguage.forProject(project)))) {
                if (existingVoice != null) {
                    voicePath = existingVoice;
                    log.info("保留分镜 {} 已替换配音: {}", scene.getSceneNo(), voicePath);
                    trace.reused(voicePath.toString());
                } else {
                    voicePath = expectedVoice;
                    voiceService.generateVoice(project, narration, emotion, voicePath.toString(),
                            scene.getDuration() == null ? null : scene.getDuration().doubleValue());
                    trace.complete(voicePath.toString());
                }
                }

                scene.setImagePath(imagePath.toString());
                scene.setVideoPath(null);
                scene.setVoicePath(voicePath.toString());
                storyboardRepository.save(scene);

                done++;
                JobProgress.scene(job, done, scenes.size(), "SCENE_READY");
                job.setProgress(JobProgress.mediaPercent(done, scenes.size(), 0));
                job.setMessage("素材生成中 " + done + "/" + scenes.size() + "，水印已写入");
                jobRepository.save(job);
            }

            JobProgress.scene(job, null, scenes.size(), "MUSIC");
            job.setMessage("准备项目背景音乐");
            jobRepository.save(job);
            musicService.prepare(project, scenes, base, jobId);
            project.setStatus("MEDIA_READY");
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);

            JobProgress.scene(job, null, scenes.size(), "VALIDATE");
            job.setProgress(85);
            job.setStatus("RUNNING");
            job.setMessage("免费素材完成，FFmpeg 合成中");
            jobRepository.save(job);
            videoService.render(projectId, jobId);
        } catch (Exception e) {
            log.error("工作台素材生成失败 projectId={}", projectId, e);
            job.setStatus("FAILED");
            job.setMessage("素材生成失败: " + e.getMessage());
            job.setErrorMessage(e.getMessage());
            jobRepository.save(job);
        }
    }

    private Path usableMediaPath(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            Path target = Paths.get(path).toAbsolutePath().normalize();
            if (Files.exists(target) && Files.size(target) >= 1024) {
                return target;
            }
        } catch (Exception ignored) {
            // 路径不可用时走自动生成
        }
        return null;
    }

    private String buildImagePrompt(Project project, Storyboard scene) {
        String copywriting = scene.getCopywriting();
        String visualPrompt = scene.getVisualPrompt();
        if ((copywriting == null || copywriting.isBlank())
                && (visualPrompt == null || visualPrompt.isBlank())) {
            return project.getTitle();
        }
        if (copywriting == null || copywriting.isBlank()) {
            return visualPrompt;
        }
        if (visualPrompt == null || visualPrompt.isBlank()) {
            return copywriting;
        }
        return "镜头文案：" + copywriting + "\n画面描述：" + visualPrompt;
    }

    private boolean writeLibraryImage(Project project, Storyboard scene, Path target) {
        try {
            String key = project.getScenicSpot() == null || project.getScenicSpot().isBlank()
                    ? project.getCity() : project.getScenicSpot();
            List<Map<String, Object>> items = ragAssetLibraryService.list("scenic", key, "", 80);
            if (items.isEmpty()) {
                items = ragAssetLibraryService.list("", key, "", 80);
            }
            if (items.isEmpty()) {
                return false;
            }
            String matchText = buildImagePrompt(project, scene);
            int sceneNo = scene.getSceneNo() == null ? 1 : scene.getSceneNo();
            int index = Math.floorMod(java.util.Objects.hash(sceneNo, matchText), items.size());
            String relative = String.valueOf(items.get(index).get("relativePath"));
            Path source = ragAssetLibraryService.resolveAsset(relative);
            VideoOutputSettings output = VideoOutputSettings.from(project);
            ImageFrameWriter.write(source, target, output.width(), output.height(), output.fitMode());
            scene.setImageSourcePath(source.toString());
            scene.setImageOrigin("REAL");
            scene.setSourceAssetKey("rag:" + relative);
            assetCatalogService.markRagUsed(relative);
            return true;
        } catch (Exception e) {
            log.warn("RAG 实拍图读取失败，使用本地演示画面: {}", e.getMessage());
            return false;
        }
    }

    private void applyWatermark(File image, Project project, int sceneNo) throws Exception {
        byte[] original = Files.readAllBytes(image.toPath());
        String payload = watermarkService.buildPayload(project.getId(), sceneNo,
                project.getCity() == null ? project.getDestination() : project.getCity(),
                project.getScenicSpot());
        Map<String, Object> embedded = watermarkService.embed(original, payload);
        Files.write(image.toPath(), (byte[]) embedded.get("image"));

        ComplianceRecord record = new ComplianceRecord();
        record.setRecordType("WATERMARK");
        record.setProjectId(project.getId());
        record.setShotSeq(sceneNo);
        record.setPayload(payload);
        record.setDigest((String) embedded.get("digest"));
        record.setDetail("LSB-PIXEL 隐形水印写入：" + image.getName());
        record.setOperator("WORKBENCH_DEMO");
        complianceRecordRepository.save(record);
    }
}
