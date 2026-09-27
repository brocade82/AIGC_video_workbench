package com.example.travelvideo.service;

import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 阶段五工作台业务编排：项目创建、文案分镜生成、分镜编辑与素材替换。
 */
@Service
@Slf4j
public class WorkbenchProjectService {

    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final JobRepository jobRepository;
    private final ComplianceRecordRepository complianceRecordRepository;
    private final WenlvAIProvider wenlvAIProvider;
    private final DemoStoryboardService demoStoryboardService;
    private final RagAssetLibraryService ragAssetLibraryService;
    private final WorkbenchMediaOptionsService mediaOptionsService;
    private final boolean scriptFallback;

    public WorkbenchProjectService(
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository,
            JobRepository jobRepository,
            ComplianceRecordRepository complianceRecordRepository,
            WenlvAIProvider wenlvAIProvider,
            DemoStoryboardService demoStoryboardService,
            RagAssetLibraryService ragAssetLibraryService,
            WorkbenchMediaOptionsService mediaOptionsService,
            @Value("${workbench.script-fallback:true}") boolean scriptFallback) {
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.jobRepository = jobRepository;
        this.complianceRecordRepository = complianceRecordRepository;
        this.wenlvAIProvider = wenlvAIProvider;
        this.demoStoryboardService = demoStoryboardService;
        this.ragAssetLibraryService = ragAssetLibraryService;
        this.mediaOptionsService = mediaOptionsService;
        this.scriptFallback = scriptFallback;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void initializeProjectSerials() {
        if (projectRepository.count() > 0) {
            renumberProjectSerials();
        }
    }

    @Transactional
    public Project createAndMaybeGenerate(Project project, boolean generateScript) {
        if (project.getTitle() == null || project.getTitle().isBlank()) {
            project.setTitle(buildTitle(project));
        }
        if (project.getStatus() == null || project.getStatus().isBlank()) {
            project.setStatus("CREATED");
        }
        boolean hasMissingSerial = projectRepository.findAllByOrderByIdAsc().stream()
                .anyMatch(existing -> existing.getSerialNo() == null);
        if (hasMissingSerial) {
            renumberProjectSerials();
        }
        if (project.getSerialNo() == null) {
            project.setSerialNo(projectRepository.findMaxSerialNo() + 1);
        }
        project = projectRepository.save(project);
        if (generateScript) {
            regenerateStoryboard(project.getId());
        }
        return projectRepository.findById(project.getId()).orElse(project);
    }

    public List<Map<String, Object>> listProjects() {
        List<Map<String, Object>> result = new ArrayList<>();
        List<Project> projects = projectRepository.findAll();
        projects.sort((a, b) -> Integer.compare(
                a.getSerialNo() == null ? 0 : a.getSerialNo(),
                b.getSerialNo() == null ? 0 : b.getSerialNo()));
        for (Project project : projects) {
            Map<String, Object> item = summary(project);
            item.put("storyboardCount", storyboardRepository.findByProjectIdOrderBySceneNo(project.getId()).size());
            result.add(item);
        }
        return result;
    }

    @Transactional
    public void deleteProjectDeep(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));

        List<Storyboard> storyboards = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
        if (!storyboards.isEmpty()) {
            storyboardRepository.deleteAll(storyboards);
            storyboardRepository.flush();
        }

        List<Job> jobs = jobRepository.findByProjectIdOrderByIdDesc(projectId);
        if (!jobs.isEmpty()) {
            jobRepository.deleteAll(jobs);
            jobRepository.flush();
        }

        List<ComplianceRecord> records = complianceRecordRepository.findByProjectIdOrderByIdDesc(projectId);
        if (!records.isEmpty()) {
            complianceRecordRepository.deleteAll(records);
            complianceRecordRepository.flush();
        }

        projectRepository.delete(project);
        deleteRuntimeFiles(projectId);
        renumberProjectSerials();
    }

    private void renumberProjectSerials() {
        List<Project> remaining = projectRepository.findAllByOrderByIdAsc();
        int serial = 1;
        for (Project project : remaining) {
            project.setSerialNo(serial++);
        }
        projectRepository.saveAll(remaining);
    }

    private void deleteRuntimeFiles(Long projectId) {
        java.nio.file.Path dataRoot = java.nio.file.Paths.get("data").toAbsolutePath().normalize();
        List<String> relativeDirs = List.of(
                "outputs/project_" + projectId,
                "projects/p" + projectId,
                "images/project_" + projectId,
                "audio/project_" + projectId,
                "music/project_" + projectId
        );
        for (String relative : relativeDirs) {
            java.nio.file.Path dir = dataRoot.resolve(relative).normalize();
            if (!dir.startsWith(dataRoot)) {
                continue;
            }
            deleteRecursively(dir);
        }
    }

    private void deleteRecursively(java.nio.file.Path dir) {
        try {
            if (!java.nio.file.Files.exists(dir)) {
                return;
            }
            try (java.util.stream.Stream<java.nio.file.Path> stream = java.nio.file.Files.walk(dir)) {
                stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        java.nio.file.Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                    }
                });
            }
        } catch (Exception e) {
            log.warn("删除项目文件失败: {}", e.getMessage());
        }
    }

    public Map<String, Object> projectDetail(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
        Map<String, Object> item = summary(project);
        List<Storyboard> storyboards = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
        List<Map<String, Object>> shotViews = new ArrayList<>();
        for (Storyboard storyboard : storyboards) {
            shotViews.add(shotView(project, storyboard));
        }
        item.put("storyboards", shotViews);
        item.put("jobs", jobRepository.findByProjectIdOrderByIdDesc(projectId));
        item.put("compliance", complianceRecordRepository.findByProjectIdOrderByIdDesc(projectId));
        return item;
    }

    public void requireExistingMedia(Long projectId, boolean requireVideoClips) {
        List<Storyboard> shots = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
        if (shots.isEmpty()) {
            throw new IllegalArgumentException("项目没有分镜，无法重新合成");
        }
        for (Storyboard shot : shots) {
            requireFile(shot.getImagePath(), shot.getSceneNo(), "画面");
            requireFile(shot.getVoicePath(), shot.getSceneNo(), "配音");
            if (requireVideoClips) {
                requireFile(shot.getVideoPath(), shot.getSceneNo(), "视频");
            }
        }
    }

    private void requireFile(String path, Integer sceneNo, String kind) {
        if (path == null || path.isBlank() || !Files.isRegularFile(Path.of(path))) {
            throw new IllegalArgumentException("镜头 " + sceneNo + " 的" + kind
                    + "素材待更新，请选择按修改重新生成并成片");
        }
    }

    @Transactional
    public Project regenerateStoryboard(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));

        List<Storyboard> generated = null;
        String source = "DEMO";
        try {
            GenerateResponseDto response = wenlvAIProvider.generateFullStoryboard(
                    project.getCity(),
                    blankToEmpty(project.getScenicSpot()),
                    project.getTheme(),
                    blankToEmpty(project.getTargetAudience()),
                    blankToEmpty(project.getVideoStyle()),
                    blankToEmpty(project.getDuration()),
                    blankToEmpty(project.getCustomMaterials()));
            generated = toStoryboards(project, response);
            project.setTitle(response.getTitle());
            project.setDescription(response.getCopywriting());
            source = "RAG+LLM";
        } catch (Exception e) {
            if (!scriptFallback) {
                log.error("完整模式不允许本地兜底，阶段二不可用", e);
                throw new RuntimeException("Stage2 文案分镜服务不可用，请先启动阶段二并确认 LLM_API_KEY：" + e.getMessage(), e);
            }
            log.warn("阶段二 API 不可用，使用本地演示分镜: {}", e.getMessage());
            generated = demoStoryboardService.generate(
                    project.getCity(), project.getScenicSpot(), project.getTheme(),
                    project.getTargetAudience(), project.getVideoStyle(),
                    project.getDuration(), project.getCustomMaterials());
            project.setTitle(buildTitle(project));
            project.setDescription(buildDemoDescription(project));
        }

        List<Storyboard> existing = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
        if (!existing.isEmpty()) {
            storyboardRepository.deleteAll(existing);
            storyboardRepository.flush();
        }

        int durationSec = durationSeconds(project.getDuration());
        int shotCount = generated.size();
        int base = shotCount == 0 ? durationSec : Math.max(3, durationSec / shotCount);
        for (int i = 0; i < generated.size(); i++) {
            Storyboard shot = generated.get(i);
            shot.setProject(project);
            if (shot.getSceneNo() == null) {
                shot.setSceneNo(i + 1);
            }
            if (shot.getDuration() == null || shot.getDuration() <= 0) {
                shot.setDuration(base);
            }
            if (shot.getCopywriting() == null || shot.getCopywriting().isBlank()) {
                shot.setCopywriting(shot.getNarration());
            }
            shot.setSubtitle(shot.getSubtitle() == null ? shot.getNarration() : shot.getSubtitle());
            shot.setEmotion(shot.getEmotion() == null ? emotionFor(project.getVideoStyle(), i) : shot.getEmotion());
            shot.setSceneType(shot.getSceneType() == null ? "中景" : shot.getSceneType());
            shot.setTransition(shot.getTransition() == null ? "切" : shot.getTransition());
        }
        storyboardRepository.saveAll(generated);

        project.setStatus("SCRIPT_READY");
        if (Boolean.TRUE.equals(project.getResultVideoReady())) {
            project.setRenderOutdated(true);
        }
        project.setUpdatedAt(LocalDateTime.now());
        projectRepository.save(project);

        saveCompliance("AUDIT", projectId, null, source, "",
                "分镜来源：" + source + "，共 " + generated.size() + " 个镜头");
        return project;
    }

    @Transactional
    public Project saveShots(Long projectId, List<Map<String, Object>> shots) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
        List<Storyboard> existing = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
        Map<Long, Storyboard> existingById = new HashMap<>();
        for (Storyboard shot : existing) {
            existingById.put(shot.getId(), shot);
        }
        Set<Long> retainedIds = new HashSet<>();
        boolean contentChanged = existing.size() != shots.size();
        List<Storyboard> result = new ArrayList<>();
        int index = 0;
        for (Map<String, Object> raw : shots) {
            Long requestedId = longValue(raw.get("id"));
            Storyboard shot = requestedId == null ? null : existingById.get(requestedId);
            SourceState before = shot == null ? null : SourceState.from(shot);
            if (shot == null) {
                shot = new Storyboard();
            } else if (!retainedIds.add(shot.getId())) {
                throw new IllegalArgumentException("分镜列表包含重复 ID: " + shot.getId());
            }
            shot.setProject(project);
            shot.setSceneNo(intValue(raw.get("sceneNo"), index + 1));
            shot.setSceneType(str(raw.get("sceneType"), "中景"));
            shot.setTransition(str(raw.get("transition"), "切"));
            shot.setVisualPrompt(str(raw.get("visualPrompt"), ""));
            shot.setCopywriting(str(raw.get("copywriting"), str(raw.get("narration"), "")));
            shot.setNarration(str(raw.get("narration"), ""));
            shot.setSubtitle(str(raw.get("subtitle"), str(raw.get("narration"), "")));
            shot.setEmotion(str(raw.get("emotion"), emotionFor(project.getVideoStyle(), index)));
            shot.setDuration(intValue(raw.get("duration"), 4));
            if (shot.getDuration() == null || shot.getDuration() <= 0) {
                shot.setDuration(4);
            }
            shot.setImagePath(str(raw.get("imagePath"), ""));
            shot.setVideoPath(str(raw.get("videoPath"), ""));
            shot.setVoicePath(str(raw.get("voicePath"), ""));
            shot.setMusicPath(str(raw.get("musicPath"), ""));
            invalidateDerivedMedia(shot, before);
            contentChanged |= before == null || !before.equals(SourceState.from(shot));
            result.add(shot);
            index++;
        }
        storyboardRepository.saveAll(result);
        List<Storyboard> removed = existing.stream()
                .filter(shot -> !retainedIds.contains(shot.getId())).toList();
        if (!removed.isEmpty()) {
            storyboardRepository.deleteAll(removed);
        }
        project.setDescription(result.stream()
                .map(Storyboard::getCopywriting)
                .filter(value -> value != null && !value.isBlank())
                .collect(java.util.stream.Collectors.joining("\n")));
        if (contentChanged && Boolean.TRUE.equals(project.getResultVideoReady())) {
            project.setRenderOutdated(true);
        }
        project.setStatus("SCRIPT_READY");
        project.setUpdatedAt(LocalDateTime.now());
        projectRepository.save(project);
        saveCompliance("AUDIT", projectId, null, "MANUAL_EDIT", "",
                "手动保存分镜：" + result.size() + " 个镜头");
        return project;
    }

    @Transactional
    public Storyboard updateStoryboard(Long storyboardId, Storyboard patch) {
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        SourceState before = SourceState.from(shot);
        if (patch.getSceneNo() != null) shot.setSceneNo(patch.getSceneNo());
        if (patch.getSceneType() != null) shot.setSceneType(patch.getSceneType());
        if (patch.getTransition() != null) shot.setTransition(patch.getTransition());
        if (patch.getVisualPrompt() != null) {
            shot.setVisualPrompt(patch.getVisualPrompt());
        }
        if (patch.getCopywriting() != null) shot.setCopywriting(patch.getCopywriting());
        if (patch.getNarration() != null) shot.setNarration(patch.getNarration());
        if (patch.getSubtitle() != null) shot.setSubtitle(patch.getSubtitle());
        if (patch.getEmotion() != null) shot.setEmotion(patch.getEmotion());
        if (patch.getDuration() != null && patch.getDuration() > 0) shot.setDuration(patch.getDuration());
        if (patch.getImagePath() != null) {
            shot.setImagePath(patch.getImagePath());
        }
        if (patch.getVideoPath() != null) shot.setVideoPath(patch.getVideoPath());
        if (patch.getVoicePath() != null) shot.setVoicePath(patch.getVoicePath());
        if (patch.getMusicPath() != null) shot.setMusicPath(patch.getMusicPath());
        invalidateDerivedMedia(shot, before);
        boolean changed = !before.equals(SourceState.from(shot));
        shot = storyboardRepository.save(shot);
        if (shot.getProject() != null) {
            Project project = shot.getProject();
            if (!Objects.equals(before.copywriting(), shot.getCopywriting())) {
                project.setDescription(storyboardRepository.findByProjectIdOrderBySceneNo(project.getId())
                        .stream().map(Storyboard::getCopywriting)
                        .filter(value -> value != null && !value.isBlank())
                        .collect(java.util.stream.Collectors.joining("\n")));
            }
            if (changed && Boolean.TRUE.equals(project.getResultVideoReady())) {
                project.setRenderOutdated(true);
            }
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);
        }
        return shot;
    }

    private void invalidateDerivedMedia(Storyboard shot, SourceState before) {
        if (before == null) return;
        boolean textChanged = !Objects.equals(before.copywriting(), blankToEmpty(shot.getCopywriting()));
        boolean visualChanged = !Objects.equals(before.visualPrompt(), blankToEmpty(shot.getVisualPrompt()));
        boolean durationChanged = !Objects.equals(before.duration(), shot.getDuration());
        boolean imageChanged = !Objects.equals(before.imagePath(), blankToEmpty(shot.getImagePath()));
        boolean voiceChanged = !Objects.equals(before.narration(), blankToEmpty(shot.getNarration()))
                || !Objects.equals(before.emotion(), blankToEmpty(shot.getEmotion()));

        if ((textChanged || visualChanged) && !isUserSelectedAsset(shot.getImagePath(), "image")) {
            shot.setImagePath(null);
            imageChanged = true;
        }
        if (imageChanged || visualChanged || durationChanged
                || !Objects.equals(before.sceneType(), blankToEmpty(shot.getSceneType()))) {
            shot.setVideoPath(null);
        }
        if ((voiceChanged || durationChanged) && !isUserSelectedAsset(shot.getVoicePath(), "voice")) {
            shot.setVoicePath(null);
        }
    }

    private boolean isUserSelectedAsset(String path, String type) {
        if (path == null || path.isBlank()) return false;
        String name = Path.of(path).getFileName().toString().toLowerCase(Locale.ROOT);
        return name.contains("_custom_" + type + "_")
                || ("image".equals(type) && name.matches(".*_library\\.[a-z0-9]+"));
    }

    private record SourceState(Integer sceneNo, String copywriting, String visualPrompt,
                               String narration, String subtitle, String emotion,
                               Integer duration, String sceneType, String transition,
                               String imagePath, String videoPath, String voicePath, String musicPath) {
        static SourceState from(Storyboard shot) {
            return new SourceState(shot.getSceneNo(), empty(shot.getCopywriting()),
                    empty(shot.getVisualPrompt()), empty(shot.getNarration()),
                    empty(shot.getSubtitle()), empty(shot.getEmotion()), shot.getDuration(),
                    empty(shot.getSceneType()), empty(shot.getTransition()),
                    empty(shot.getImagePath()), empty(shot.getVideoPath()),
                    empty(shot.getVoicePath()), empty(shot.getMusicPath()));
        }

        private static String empty(String value) {
            return value == null ? "" : value;
        }
    }

    @Transactional
    public Map<String, Object> replaceStoryboardImage(Long storyboardId, String relativePath) throws Exception {
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        Project project = shot.getProject() == null ? null : projectRepository.findById(shot.getProject().getId()).orElse(null);
        if (project == null) {
            throw new IllegalArgumentException("分镜缺少项目信息");
        }
        String sceneName = "scene_" + shot.getSceneNo() + "_library";
        String copied = ragAssetLibraryService.copyToProject(relativePath, project.getId(), sceneName);
        shot.setImagePath(copied);
        shot.setVideoPath(null);
        storyboardRepository.save(shot);
        project.setUpdatedAt(LocalDateTime.now());
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        projectRepository.save(project);
        saveCompliance("LICENSE", project.getId(), shot.getSceneNo(), relativePath, "",
                "已从浙江文旅 RAG 素材库替换画面");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("storyboardId", shot.getId());
        result.put("imageUrl", publicUrl(copied));
        result.put("imagePath", copied);
        return result;
    }

    @Transactional
    public Map<String, Object> replaceStoryboardMedia(
            Long storyboardId, String type, MultipartFile file, String source) throws Exception {
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        Project project = shot.getProject() == null ? null : projectRepository.findById(shot.getProject().getId()).orElse(null);
        if (project == null) {
            throw new IllegalArgumentException("分镜缺少项目信息");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传文件不能为空");
        }

        String kind = type == null ? "" : type.toLowerCase(Locale.ROOT);
        if (!"image".equals(kind) && !"voice".equals(kind)) {
            throw new IllegalArgumentException("type 仅支持 image 或 voice");
        }

        java.nio.file.Path dir = java.nio.file.Paths.get("data", "projects", "p" + project.getId())
                .toAbsolutePath().normalize();
        java.nio.file.Files.createDirectories(dir);
        String sceneName = "scene_" + shot.getSceneNo() + "_custom_" + kind + "_" + System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();

        if ("image".equals(kind)) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(file.getBytes()));
            if (image == null) {
                throw new IllegalArgumentException("图片无法解析，请上传 PNG/JPG/WebP 等图片");
            }
            java.nio.file.Path target = dir.resolve(sceneName + ".png");
            ImageIO.write(image, "png", target.toFile());
            shot.setImagePath(target.toString());
            shot.setVideoPath(null);
            result.put("imageUrl", publicUrl(target.toString()));
            result.put("imagePath", target.toString());
        } else {
            String ext = extension(file.getOriginalFilename());
            java.nio.file.Path target = dir.resolve(sceneName + "." + ext);
            try (java.io.InputStream input = file.getInputStream()) {
                java.nio.file.Files.copy(input, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            shot.setVoicePath(target.toString());
            result.put("voiceUrl", publicUrl(target.toString()));
            result.put("voicePath", target.toString());
        }

        storyboardRepository.save(shot);
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        project.setUpdatedAt(LocalDateTime.now());
        projectRepository.save(project);
        saveCompliance("LICENSE", project.getId(), shot.getSceneNo(), source == null ? "" : source, "",
                "用户上传替换" + ("image".equals(kind) ? "画面" : "配音") + "素材");
        result.put("storyboardId", shot.getId());
        result.put("sceneNo", shot.getSceneNo());
        result.put("type", kind);
        return result;
    }

    private String extension(String filename) {
        String name = filename == null ? "" : filename;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "mp3";
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return ext.isBlank() ? "mp3" : ext;
    }

    public Map<String, Object> shotView(Project project, Storyboard shot) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", shot.getId());
        view.put("sceneNo", shot.getSceneNo());
        view.put("sceneType", shot.getSceneType());
        view.put("transition", shot.getTransition());
        view.put("visualPrompt", shot.getVisualPrompt());
        view.put("copywriting", shot.getCopywriting() == null || shot.getCopywriting().isBlank()
                ? shot.getNarration() : shot.getCopywriting());
        view.put("narration", shot.getNarration());
        view.put("subtitle", shot.getSubtitle());
        view.put("emotion", shot.getEmotion());
        view.put("duration", shot.getDuration());
        String imageUrl = publicUrl(shot.getImagePath());
        if (imageUrl.isBlank()) {
            imageUrl = String.valueOf(ragAssetLibraryService.toPublicUrl(shot.getImagePath()).get("url"));
        }
        view.put("imageUrl", imageUrl);
        view.put("videoUrl", publicUrl(shot.getVideoPath()));
        view.put("voiceUrl", publicUrl(shot.getVoicePath()));
        view.put("musicUrl", publicUrl(shot.getMusicPath()));
        view.put("imagePath", shot.getImagePath());
        view.put("videoPath", shot.getVideoPath());
        view.put("voicePath", shot.getVoicePath());
        view.put("musicPath", shot.getMusicPath());
        view.put("libraryUrl", ragAssetLibraryService.sampleUrl(
                project.getScenicSpot() == null || project.getScenicSpot().isBlank()
                        ? project.getCity() : project.getScenicSpot()));
        return view;
    }

    private List<Storyboard> toStoryboards(Project project, GenerateResponseDto response) {
        List<Storyboard> result = new ArrayList<>();
        if (response.getStoryboard() == null) {
            return result;
        }
        List<String> copywritingSegments = splitCopywriting(response.getCopywriting());
        int index = 0;
        for (GenerateResponseDto.StoryboardShotDto dto : response.getStoryboard()) {
            Storyboard shot = new Storyboard();
            shot.setSceneNo(dto.getShotId());
            shot.setSceneType(dto.getSceneType());
            shot.setVisualPrompt(dto.getVisualDescription());
            String shotCopywriting = dto.getCopywriting();
            if (shotCopywriting == null || shotCopywriting.isBlank()) {
                shotCopywriting = index < copywritingSegments.size()
                        ? copywritingSegments.get(index) : dto.getNarration();
            }
            shot.setCopywriting(shotCopywriting);
            shot.setNarration(dto.getNarration());
            shot.setSubtitle(subtitleFor(dto));
            shot.setTransition(dto.getTransition());
            shot.setEmotion(dto.getEmotion() == null || dto.getEmotion().isBlank()
                    ? emotionFor(project.getVideoStyle(), dto.getShotId() == null ? 0 : dto.getShotId() - 1)
                    : dto.getEmotion());
            shot.setDuration(dto.getDurationSeconds() == null
                    ? parseSeconds(dto.getDuration())
                    : Math.max(2, (int) Math.round(dto.getDurationSeconds())));
            shot.setImagePath(candidateImagePath(dto));
            result.add(shot);
            index++;
        }
        return result;
    }

    private String candidateImagePath(GenerateResponseDto.StoryboardShotDto dto) {
        if (dto.getCandidateImages() == null || dto.getCandidateImages().isEmpty()) {
            return null;
        }
        for (GenerateResponseDto.CandidateImageDto candidate : dto.getCandidateImages()) {
            if (candidate.getAbsPath() != null && !candidate.getAbsPath().isBlank()) {
                try {
                    Path absolute = Paths.get(candidate.getAbsPath()).toAbsolutePath().normalize();
                    if (Files.isRegularFile(absolute)) {
                        return absolute.toString();
                    }
                } catch (Exception ignored) {
                    // 无效绝对路径时继续尝试受素材库根目录约束的 local_path。
                }
            }
            String relative = candidate.getLocalPath();
            if (relative == null || relative.isBlank()) {
                continue;
            }
            relative = relative.replace('\\', '/');
            if (relative.startsWith("img/")) {
                relative = relative.substring("img/".length());
            }
            try {
                return ragAssetLibraryService.resolveAsset(relative).toString();
            } catch (Exception ignored) {
                // 尝试下一张候选图；所有候选无效时仍保留无图分镜。
            }
        }
        return null;
    }

    private String subtitleFor(GenerateResponseDto.StoryboardShotDto dto) {
        String chinese = dto.getSubtitleZh();
        String english = dto.getSubtitleEn();
        if (chinese != null && !chinese.isBlank() && english != null && !english.isBlank()) {
            return chinese.trim() + "||" + english.trim();
        }
        if (dto.getSubtitle() != null && !dto.getSubtitle().isBlank()) {
            return dto.getSubtitle();
        }
        return dto.getNarration();
    }

    private List<String> splitCopywriting(String copywriting) {
        List<String> segments = new ArrayList<>();
        if (copywriting == null || copywriting.isBlank()) {
            return segments;
        }
        for (String segment : copywriting.split("(?i)\\s*/shot/\\s*")) {
            String value = segment.trim();
            if (!value.isBlank()) {
                segments.add(value);
            }
        }
        return segments;
    }

    private String buildTitle(Project project) {
        String place = project.getScenicSpot() == null || project.getScenicSpot().isBlank()
                ? project.getCity() : project.getScenicSpot();
        String theme = project.getTheme() == null || project.getTheme().isBlank() ? "诗画之旅" : project.getTheme();
        return place + " · " + theme;
    }

    private String buildDemoDescription(Project project) {
        return "本地演示分镜：" + buildTitle(project)
                + "；配置 LLM_API_KEY 并启动阶段二服务后，将自动切换为 RAG+LLM 分镜。";
    }

    private String publicUrl(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("/data/") || normalized.startsWith("/rag-assets/")) {
            return path;
        }
        if (normalized.startsWith("data/")) {
            return "/" + normalized;
        }
        int idx = normalized.indexOf("/data/");
        if (idx >= 0) {
            return normalized.substring(idx);
        }
        return "";
    }

    private int parseSeconds(String duration) {
        if (duration == null) {
            return 4;
        }
        String numeric = duration.replaceAll("[^0-9]", "");
        try {
            return numeric.isEmpty() ? 4 : Math.max(2, Integer.parseInt(numeric));
        } catch (NumberFormatException e) {
            return 4;
        }
    }

    private int durationSeconds(String duration) {
        if (duration == null) {
            return 30;
        }
        return switch (duration) {
            case "15s" -> 15;
            case "30s" -> 30;
            case "60s" -> 60;
            case "90s" -> 90;
            case "3min" -> 180;
            default -> 30;
        };
    }

    private String emotionFor(String style, int index) {
        if (style == null) {
            return index % 2 == 0 ? "温暖" : "宁静";
        }
        if (style.contains("活泼") || style.contains("快剪")) {
            return index % 2 == 0 ? "欢快" : "温暖";
        }
        if (style.contains("大气") || style.contains("磅礴") || style.contains("科技")) {
            return index % 2 == 0 ? "激昂" : "庄重";
        }
        return index % 2 == 0 ? "温暖" : "宁静";
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value;
    }

    private Integer intValue(Object value, int fallback) {
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private Long longValue(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String str(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private Map<String, Object> summary(Project project) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", project.getId());
        item.put("serialNo", project.getSerialNo() == null ? 0 : project.getSerialNo());
        item.put("title", project.getTitle());
        item.put("destination", project.getDestination());
        item.put("city", project.getCity() == null ? project.getDestination() : project.getCity());
        item.put("scenicSpot", project.getScenicSpot());
        item.put("theme", project.getTheme());
        item.put("targetAudience", project.getTargetAudience());
        item.put("videoStyle", project.getVideoStyle());
        item.put("duration", project.getDuration());
        item.put("voiceProvider", project.getVoiceProvider() == null
                ? WorkbenchMediaOptionsService.EDGE : project.getVoiceProvider());
        item.put("videoProvider", project.getVideoProvider() == null
                ? mediaOptionsService.videoForProject(project) : project.getVideoProvider());
        item.put("customMaterials", project.getCustomMaterials());
        item.put("description", project.getDescription());
        item.put("status", project.getStatus());
        item.put("createdAt", project.getCreatedAt());
        item.put("updatedAt", project.getUpdatedAt());
        item.put("coverUrl", publicUrl(project.getCoverPath()));
        item.put("resultVideoPath", project.getResultVideoPath());
        item.put("resultVideoUrl", publicUrl(project.getResultVideoPath()));
        item.put("resultVideoReady", Boolean.TRUE.equals(project.getResultVideoReady()));
        item.put("renderOutdated", Boolean.TRUE.equals(project.getRenderOutdated()));
        return item;
    }

    private void saveCompliance(String type, Long projectId, Integer shotSeq, String payload, String digest, String detail) {
        ComplianceRecord record = new ComplianceRecord();
        record.setRecordType(type);
        record.setProjectId(projectId);
        record.setShotSeq(shotSeq);
        record.setPayload(payload);
        record.setDigest(digest);
        record.setDetail(detail);
        record.setOperator("WORKBENCH");
        complianceRecordRepository.save(record);
    }
}
