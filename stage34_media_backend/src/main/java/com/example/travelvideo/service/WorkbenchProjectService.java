package com.example.travelvideo.service;

import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.entity.Asset;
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
import java.time.LocalDateTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
    private final java.util.concurrent.ConcurrentHashMap<Long, Thread> contentOperations = new java.util.concurrent.ConcurrentHashMap<>();

    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final JobRepository jobRepository;
    private final ComplianceRecordRepository complianceRecordRepository;
    private final WenlvAIProvider wenlvAIProvider;
    private final DemoStoryboardService demoStoryboardService;
    private final RagAssetLibraryService ragAssetLibraryService;
    private final AssetCatalogService assetCatalogService;
    private final WorkbenchMediaOptionsService mediaOptionsService;
    private final SafetyService safetyService;
    private final boolean scriptFallback;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GenerationArchiveService generationArchive;

    public WorkbenchProjectService(
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository,
            JobRepository jobRepository,
            ComplianceRecordRepository complianceRecordRepository,
            WenlvAIProvider wenlvAIProvider,
            DemoStoryboardService demoStoryboardService,
            RagAssetLibraryService ragAssetLibraryService,
            AssetCatalogService assetCatalogService,
            WorkbenchMediaOptionsService mediaOptionsService,
            SafetyService safetyService,
            @Value("${workbench.script-fallback:true}") boolean scriptFallback) {
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.jobRepository = jobRepository;
        this.complianceRecordRepository = complianceRecordRepository;
        this.wenlvAIProvider = wenlvAIProvider;
        this.demoStoryboardService = demoStoryboardService;
        this.ragAssetLibraryService = ragAssetLibraryService;
        this.assetCatalogService = assetCatalogService;
        this.mediaOptionsService = mediaOptionsService;
        this.safetyService = safetyService;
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
            item.put("storyboardCount", storyboardCount(project.getId()));
            item.put("latestJob", jobRepository.findFirstByProjectIdOrderByIdDesc(project.getId()));
            result.add(item);
        }
        return result;
    }

    public int storyboardCount(Long projectId) {
        return Math.toIntExact(storyboardRepository.countByProjectId(projectId));
    }

    @Transactional
    public void deleteProjectDeep(Long projectId) {
        requireIdleProject(projectId);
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
        try {
            item.put("ragSources", new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                    project.getRagSourcesJson() == null ? "[]" : project.getRagSourcesJson(), List.class));
        } catch (Exception e) { item.put("ragSources", List.of()); }
        item.put("selectedAssetIds", project.getSelectedAssetIds());
        try {
            item.put("contentPlan", project.getContentPlanJson() == null ? Map.of()
                    : new com.fasterxml.jackson.databind.ObjectMapper().readValue(project.getContentPlanJson(), Map.class));
        } catch (Exception e) { item.put("contentPlan", Map.of()); }
        item.put("stage2ArchiveId", project.getStage2ArchiveId());
        item.put("contentArchiveId", project.getContentArchiveId());
        item.put("contentNeedsStoryboard", Boolean.TRUE.equals(project.getContentNeedsStoryboard()));
        var technical = VideoGenerationSettings.from(project);
        item.put("videoFps", technical.fps()); item.put("videoSteps", technical.steps()); item.put("videoSeed", technical.seed());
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
        return regenerateStoryboard(projectId, false);
    }

    @Transactional
    public Project regenerateStoryboard(Long projectId, boolean useSavedContent) {
        return withContentOperation(projectId, () -> regenerateStoryboardInternal(projectId, useSavedContent));
    }

    private Project regenerateStoryboardInternal(Long projectId, boolean useSavedContent) {
        requireIdleProject(projectId);
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));

        String theme = WorkbenchThemePolicy.requireGeneratable(project.getTheme());
        List<Storyboard> generated = null;
        String source = "DEMO";
        try (var trace = GenerationInputRecorder.open(generationArchive, projectId, null, null, null,
                "STAGE2", "stage2", Map.of("originalRequirements", blankToEmpty(project.getCustomMaterials())))) {
            GenerateResponseDto response = useSavedContent ? generateFromContent(project, "storyboard") : wenlvAIProvider.generateFullStoryboard(
                    project.getCity(),
                    blankToEmpty(project.getScenicSpot()),
                    theme,
                    blankToEmpty(project.getTargetAudience()),
                    blankToEmpty(project.getVideoStyle()),
                    blankToEmpty(project.getDuration()),
                    blankToEmpty(project.getCustomMaterials()), VideoOutputSettings.from(project).aspectRatio(),
                    VoiceLanguage.forProject(project));
            String generatedPlan = mergeGeneratedContentPlan(project, response.getContentPlan(), useSavedContent);
            generated = toStoryboards(project, response);
            if (!useSavedContent) {
                project.setTitle(response.getTitle());
                project.setDescription(response.getCopywriting());
            }
            project.setContentPlanJson(generatedPlan);
            LocalDateTime generatedAt = LocalDateTime.now();
            project.setContentSavedAt(generatedAt);
            if (!useSavedContent) project.setContentGeneratedAt(generatedAt);
            project.setStoryboardGeneratedAt(generatedAt);
            project.setStage2ArchiveId(generationArchive == null ? null : trace.id());
            project.setContentArchiveId(generationArchive == null ? null : trace.id());
            project.setContentNeedsStoryboard(false);
            trace.complete(null);
            try {
                project.setRagSourcesJson(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                        response.getRagSources() == null ? List.of() : response.getRagSources()));
            } catch (Exception e) { throw new IllegalArgumentException("阶段二资料来源格式无效", e); }
            source = "RAG+LLM";
        } catch (Exception e) {
            if (e instanceof com.example.travelvideo.provider.Stage2NarrationBudgetException budget) throw budget;
            if (!scriptFallback || useSavedContent) {
                log.error("阶段二文案分镜生成失败", e);
                throw new RuntimeException("阶段二文案分镜生成失败：" + e.getMessage(), e);
            }
            log.warn("阶段二 API 不可用，使用本地演示分镜: {}", e.getMessage());
            generated = demoStoryboardService.generate(
                    project.getCity(), project.getScenicSpot(), theme,
                    project.getTargetAudience(), project.getVideoStyle(),
                    project.getDuration(), project.getCustomMaterials());
            project.setTitle(buildTitle(project));
            project.setDescription(buildDemoDescription(project));
            project.setRagSourcesJson("[]");
            // 演示回退没有新的策划，保留已有有效内容。
            project.setContentSavedAt(LocalDateTime.now());
            project.setStoryboardGeneratedAt(LocalDateTime.now());
            project.setContentNeedsStoryboard(false);
            project.setStage2ArchiveId(null);
        }

        VideoDurationSettings.fitGeneratedShots(project.getDuration(), generated);
        StoryboardTimeline.update(generated);
        safetyService.requireSafe("生成文案", project.getDescription(), false);
        for (Storyboard shot : generated) {
            if (VoiceLanguage.ENGLISH.equals(VoiceLanguage.forProject(project))) {
                shot.setNarration(VoiceLanguage.textFor(project, shot));
            }
            validateShot(shot);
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
        applySelectedImages(project, generated);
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

    private Project withContentOperation(Long id, java.util.function.Supplier<Project> action) {
        if (contentOperations.putIfAbsent(id, Thread.currentThread()) != null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "当前项目正在生成内容，请等待完成");
        try { return action.get(); } finally { contentOperations.remove(id, Thread.currentThread()); }
    }

    private GenerateResponseDto generateFromContent(Project project, String mode) throws Exception {
        if ("storyboard".equals(mode) && blankToEmpty(project.getDescription()).isBlank())
            throw new IllegalArgumentException("请先填写或生成完整文案");
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var plan = normalizedContentPlan(project.getContentPlanJson() == null ? null : json.readTree(project.getContentPlanJson()));
        if (plan.isEmpty()) plan = null;
        GenerateResponseDto response = wenlvAIProvider.generateFullStoryboard(project.getCity(), blankToEmpty(project.getScenicSpot()),
                WorkbenchThemePolicy.requireGeneratable(project.getTheme()), blankToEmpty(project.getTargetAudience()),
                blankToEmpty(project.getVideoStyle()), blankToEmpty(project.getDuration()), blankToEmpty(project.getCustomMaterials()),
                VideoOutputSettings.from(project).aspectRatio(), VoiceLanguage.forProject(project), plan,
                "storyboard".equals(mode) ? project.getDescription() : null, project.getTitle(), mode);
        if (response == null || !mode.equals(response.getGenerationMode()))
            throw new IllegalArgumentException("阶段二尚未支持按已保存内容生成，请更新并重启阶段二");
        return response;
    }

    private static final List<String> CONTENT_PLAN_FIELDS = List.of(
            "core_angle", "emotional_tone", "key_elements", "narrative_rhythm", "style_notes");

    private boolean hasPlanValue(com.fasterxml.jackson.databind.JsonNode value) {
        if (value == null || value.isNull()) return false;
        if (value.isTextual()) return !value.asText().isBlank();
        if (value.isArray() || value.isObject()) {
            for (var child : value) if (hasPlanValue(child)) return true;
            return false;
        }
        return true;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode normalizedContentPlan(com.fasterxml.jackson.databind.JsonNode plan) {
        var normalized = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        if (plan == null || plan.isNull()) return normalized;
        if (!plan.isObject()) throw new IllegalArgumentException("内容策划必须为对象");
        boolean meaningful = CONTENT_PLAN_FIELDS.stream().anyMatch(key -> hasPlanValue(plan.get(key)));
        if (!meaningful) return normalized;
        plan.fields().forEachRemaining(entry -> {
            if (hasPlanValue(entry.getValue())) normalized.set(entry.getKey(), entry.getValue().deepCopy());
        });
        return normalized;
    }

    private String mergeGeneratedContentPlan(Project project, com.fasterxml.jackson.databind.JsonNode generated,
                                            boolean requirePlan) throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var previous = normalizedContentPlan(project.getContentPlanJson() == null ? null : json.readTree(project.getContentPlanJson()));
        var merged = previous.deepCopy();
        var incoming = normalizedContentPlan(generated);
        incoming.fields().forEachRemaining(entry -> merged.set(entry.getKey(), entry.getValue().deepCopy()));
        if (requirePlan && merged.isEmpty())
            throw new IllegalArgumentException("阶段二未返回有效内容策划，原有文案与分镜已保留，请重试");
        safetyService.requireSafe("生成内容策划", merged.toString(), false);
        return merged.toString();
    }

    @Transactional
    public Project saveContent(Long projectId, String title, Map<String, Object> plan, String copywriting, String requirements) {
        requireIdleProject(projectId);
        Project project = projectRepository.findById(projectId).orElseThrow(() -> new IllegalArgumentException("项目不存在"));
        if (title == null || title.isBlank() || title.length() > 200) throw new IllegalArgumentException("标题需为 1–200 字");
        copywriting = blankToEmpty(copywriting); requirements = blankToEmpty(requirements);
        if (copywriting.length() > 20000 || requirements.length() > 5000) throw new IllegalArgumentException("文案或创作要求过长");
        if (plan != null) {
            for (String key : List.of("core_angle", "emotional_tone", "narrative_rhythm", "style_notes"))
                if (plan.containsKey(key) && !(plan.get(key) instanceof String)) throw new IllegalArgumentException("内容策划的文本字段格式无效：" + key);
            if (plan.containsKey("key_elements") && (!(plan.get("key_elements") instanceof List<?> elements)
                    || elements.stream().anyMatch(item -> !(item instanceof String))))
                throw new IllegalArgumentException("核心元素需为文本列表");
        }
        String planJson;
        boolean planChanged;
        try {
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var normalized = normalizedContentPlan(json.valueToTree(plan));
            planJson = normalized.toString();
            var previous = normalizedContentPlan(project.getContentPlanJson() == null ? null : json.readTree(project.getContentPlanJson()));
            planChanged = !normalized.equals(previous);
        }
        catch (Exception e) { throw new IllegalArgumentException("内容策划格式无效", e); }
        if (planJson.length() > 20000) throw new IllegalArgumentException("内容策划过长");
        safetyService.requireSafe("项目标题", title, false); safetyService.requireSafe("内容策划", planJson, false);
        safetyService.requireSafe("完整文案", copywriting, false); safetyService.requireSafe("创作要求", requirements, false);
        boolean changed = !java.util.Objects.equals(title.trim(), project.getTitle())
                || planChanged
                || !java.util.Objects.equals(copywriting, blankToEmpty(project.getDescription()))
                || !java.util.Objects.equals(requirements, blankToEmpty(project.getCustomMaterials()));
        project.setTitle(title.trim()); project.setContentPlanJson(planJson);
        project.setDescription(copywriting); project.setCustomMaterials(requirements);
        if (changed) project.setContentNeedsStoryboard(true);
        project.setContentSavedAt(LocalDateTime.now());
        project.setUpdatedAt(project.getContentSavedAt());
        return projectRepository.save(project);
    }

    @Transactional
    public Project generateCopywriting(Long projectId) {
        return withContentOperation(projectId, () -> generateCopywritingInternal(projectId));
    }

    private Project generateCopywritingInternal(Long projectId) {
        requireIdleProject(projectId);
        Project project = projectRepository.findById(projectId).orElseThrow(() -> new IllegalArgumentException("项目不存在"));
        try (var trace = GenerationInputRecorder.open(generationArchive, projectId, null, null, null,
                "STAGE2", "stage2", Map.of("mode", "copywriting"))) {
            GenerateResponseDto response = generateFromContent(project, "copywriting");
            if (response.getCopywriting() == null || response.getCopywriting().isBlank()) throw new IllegalArgumentException("阶段二未返回文案");
            safetyService.requireSafe("生成文案", response.getCopywriting(), false);
            safetyService.requireSafe("生成标题", response.getTitle(), false);
            String generatedPlan = mergeGeneratedContentPlan(project, response.getContentPlan(), true);
            project.setTitle(response.getTitle()); project.setDescription(response.getCopywriting());
            project.setContentPlanJson(generatedPlan);
            project.setRagSourcesJson(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    response.getRagSources() == null ? List.of() : response.getRagSources()));
            project.setContentArchiveId(generationArchive == null ? null : trace.id());
            project.setContentNeedsStoryboard(true);
            project.setContentSavedAt(LocalDateTime.now());
            project.setContentGeneratedAt(project.getContentSavedAt());
            project.setUpdatedAt(project.getContentSavedAt());
            projectRepository.save(project); trace.complete(null);
            return project;
        } catch (Exception e) { throw new RuntimeException("按当前策划生成文案失败：" + e.getMessage(), e); }
    }

    @Transactional
    public Project saveVideoSettings(Long projectId, VideoGenerationSettings settings) {
        requireIdleProject(projectId);
        Project project = projectRepository.findById(projectId).orElseThrow(() -> new IllegalArgumentException("项目不存在"));
        if (!List.of(WorkbenchMediaOptionsService.COMFYUI_CLOUD, WorkbenchMediaOptionsService.COMFYUI_CLOUD_NEW)
                .contains(project.getVideoProvider() == null ? "" : project.getVideoProvider()))
            throw new IllegalArgumentException("当前视频服务不支持 ComfyUI 技术参数");
        if (!VideoGenerationSettings.from(project).equals(settings)) {
            for (Storyboard shot : storyboardRepository.findByProjectIdOrderBySceneNo(projectId)) {
                shot.setVideoFingerprint("settings-outdated");
                storyboardRepository.save(shot);
            }
            if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        }
        settings.apply(project); project.setUpdatedAt(LocalDateTime.now());
        return projectRepository.save(project);
    }

    private void applySelectedImages(Project project, List<Storyboard> shots) {
        if (project.getSelectedAssetIds() == null || project.getSelectedAssetIds().isEmpty() || shots.isEmpty()) return;
        List<Asset> selected = assetCatalogService.requireAuthorizedImages(project.getSelectedAssetIds());
        if (selected.isEmpty()) return;
        Path projectDir = Paths.get("data", "projects", "p" + project.getId()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(projectDir);
            for (int i = 0; i < shots.size(); i++) {
                Asset asset = selected.get(i % selected.size());
                Path source = Path.of(asset.getFilePath()).toAbsolutePath().normalize();
                String name = source.getFileName().toString();
                int dot = name.lastIndexOf('.');
                String extension = dot < 0 ? ".png" : name.substring(dot).toLowerCase(Locale.ROOT);
                Path target = projectDir.resolve("selected_asset_" + asset.getId() + "_scene_" + (i + 1) + extension);
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                shots.get(i).setImagePath(target.toString());
                shots.get(i).setImageOrigin(AssetProvenance.origin(asset));
                shots.get(i).setSourceAssetKey(String.valueOf(asset.getId()));
                shots.get(i).setImageSourcePath(target.toString());
                shots.get(i).setImageUserSelected(true);
                assetCatalogService.markUploadedUsed(asset.getId());
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("复制自定义图片到项目失败: " + e.getMessage(), e);
        }
    }

    @Transactional
    public Project saveShots(Long projectId, List<Map<String, Object>> shots) {
        requireIdleProject(projectId);
        for (Map<String, Object> raw : shots) {
            safetyService.requireSafe("分镜文案", String.valueOf(raw.getOrDefault("copywriting", "")), false);
            safetyService.requireSafe("分镜台词", String.valueOf(raw.getOrDefault("narration", "")), false);
            safetyService.requireSafe("分镜字幕", String.valueOf(raw.getOrDefault("subtitle", "")), false);
            safetyService.requireSafe("画面提示词", String.valueOf(raw.getOrDefault("visualPrompt", "")), true);
            safetyService.requireSafe("镜头运动", String.valueOf(raw.getOrDefault("cameraMovement", "")), true);
            safetyService.requireSafe("视频生成提示词", String.valueOf(raw.getOrDefault("generationPrompt", "")), true);
        }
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
            if (raw.containsKey("shotType")) shot.setShotType(StoryboardTimeline.requireType(str(raw.get("shotType"), "正片")));
            if (raw.containsKey("generationPrompt")) shot.setGenerationPrompt(str(raw.get("generationPrompt"), ""));
            shot.setTransition(str(raw.get("transition"), "切"));
            if (raw.containsKey("cameraMovement")) shot.setCameraMovement(str(raw.get("cameraMovement"), ""));
            shot.setVisualPrompt(str(raw.get("visualPrompt"), ""));
            shot.setCopywriting(str(raw.get("copywriting"), str(raw.get("narration"), "")));
            shot.setNarration(str(raw.get("narration"), ""));
            shot.setSubtitle(str(raw.get("subtitle"), str(raw.get("narration"), "")));
            shot.setEmotion(str(raw.get("emotion"), emotionFor(project.getVideoStyle(), index)));
            if (raw.containsKey("bgmStyle")) shot.setBgmStyle(str(raw.get("bgmStyle"), ""));
            shot.setDuration(intValue(raw.get("duration"), 4));
            if (shot.getDuration() == null || shot.getDuration() <= 0) {
                shot.setDuration(4);
            }
            shot.setImagePath(unchangedMediaPath(raw, "imagePath", shot.getImagePath()));
            shot.setVideoPath(unchangedMediaPath(raw, "videoPath", shot.getVideoPath()));
            shot.setVoicePath(unchangedMediaPath(raw, "voicePath", shot.getVoicePath()));
            shot.setMusicPath(unchangedMediaPath(raw, "musicPath", shot.getMusicPath()));
            invalidateDerivedMedia(shot, before);
            contentChanged |= before == null || !before.equals(SourceState.from(shot));
            result.add(shot);
            index++;
        }
        StoryboardTimeline.update(result);
        storyboardRepository.saveAll(result);
        List<Storyboard> removed = existing.stream()
                .filter(shot -> !retainedIds.contains(shot.getId())).toList();
        if (!removed.isEmpty()) {
            storyboardRepository.deleteAll(removed);
        }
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
        if (patch.getCopywriting() != null) safetyService.requireSafe("分镜文案", patch.getCopywriting(), false);
        if (patch.getNarration() != null) safetyService.requireSafe("分镜台词", patch.getNarration(), false);
        if (patch.getSubtitle() != null) safetyService.requireSafe("分镜字幕", patch.getSubtitle(), false);
        if (patch.getVisualPrompt() != null) safetyService.requireSafe("画面提示词", patch.getVisualPrompt(), true);
        if (patch.getCameraMovement() != null) safetyService.requireSafe("镜头运动", patch.getCameraMovement(), true);
        if (patch.getGenerationPrompt() != null) safetyService.requireSafe("视频生成提示词", patch.getGenerationPrompt(), true);
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        requireUnchangedMediaPath("imagePath", shot.getImagePath(), patch.getImagePath());
        if (shot.getProject() != null) requireIdleProject(shot.getProject().getId());
        requireUnchangedMediaPath("videoPath", shot.getVideoPath(), patch.getVideoPath());
        requireUnchangedMediaPath("voicePath", shot.getVoicePath(), patch.getVoicePath());
        requireUnchangedMediaPath("musicPath", shot.getMusicPath(), patch.getMusicPath());
        SourceState before = SourceState.from(shot);
        if (patch.getSceneNo() != null) shot.setSceneNo(patch.getSceneNo());
        if (patch.getSceneType() != null) shot.setSceneType(patch.getSceneType());
        if (patch.getShotType() != null) shot.setShotType(StoryboardTimeline.requireType(patch.getShotType()));
        if (patch.getGenerationPrompt() != null) shot.setGenerationPrompt(patch.getGenerationPrompt());
        if (patch.getTransition() != null) shot.setTransition(patch.getTransition());
        if (patch.getCameraMovement() != null) shot.setCameraMovement(patch.getCameraMovement());
        if (patch.getVisualPrompt() != null) {
            shot.setVisualPrompt(patch.getVisualPrompt());
        }
        if (patch.getCopywriting() != null) shot.setCopywriting(patch.getCopywriting());
        if (patch.getNarration() != null) shot.setNarration(patch.getNarration());
        if (patch.getSubtitle() != null) shot.setSubtitle(patch.getSubtitle());
        if (patch.getEmotion() != null) shot.setEmotion(patch.getEmotion());
        if (patch.getBgmStyle() != null) shot.setBgmStyle(patch.getBgmStyle());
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
            if (changed && Boolean.TRUE.equals(project.getResultVideoReady())) {
                project.setRenderOutdated(true);
            }
            List<Storyboard> ordered = storyboardRepository.findByProjectIdOrderBySceneNo(project.getId());
            StoryboardTimeline.update(ordered);
            storyboardRepository.saveAll(ordered);
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);
        }
        return shot;
    }

    public void requireSafeProject(Long projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
        safetyService.requireSafe("项目说明", project.getDescription(), false);
        for (Storyboard shot : storyboardRepository.findByProjectIdOrderBySceneNo(projectId)) validateShot(shot);
    }

    private void validateShot(Storyboard shot) {
        safetyService.requireSafe("分镜文案", shot.getCopywriting(), false);
        safetyService.requireSafe("分镜台词", shot.getNarration(), false);
        safetyService.requireSafe("分镜字幕", shot.getSubtitle(), false);
        safetyService.requireSafe("画面提示词", shot.getVisualPrompt(), true);
        safetyService.requireSafe("镜头运动", shot.getCameraMovement(), true);
        safetyService.requireSafe("视频生成提示词", shot.getGenerationPrompt(), true);
    }

    private String unchangedMediaPath(Map<String, Object> raw, String key, String existing) {
        if (!raw.containsKey(key) || raw.get(key) == null) return blankToEmpty(existing);
        String proposed = String.valueOf(raw.get(key));
        requireUnchangedMediaPath(key, existing, proposed);
        return blankToEmpty(existing);
    }

    private void requireUnchangedMediaPath(String key, String existing, String proposed) {
        if (proposed != null && !Objects.equals(blankToEmpty(existing), blankToEmpty(proposed))) {
            throw new IllegalArgumentException(key + " 只能通过已审核素材选择接口修改");
        }
    }

    private void invalidateDerivedMedia(Storyboard shot, SourceState before) {
        if (before == null) return;
        if (StoryboardImageSelection.isUserSelected(shot)) shot.setImageUserSelected(true);
        boolean textChanged = !Objects.equals(before.copywriting(), blankToEmpty(shot.getCopywriting()));
        boolean visualChanged = !Objects.equals(before.visualPrompt(), blankToEmpty(shot.getVisualPrompt()));
        boolean promptChanged = !Objects.equals(before.generationPrompt(), blankToEmpty(shot.getGenerationPrompt()))
                || !Objects.equals(before.shotType(), blankToEmpty(shot.getShotType()));
        boolean durationChanged = !Objects.equals(before.duration(), shot.getDuration());
        boolean imageChanged = !Objects.equals(before.imagePath(), blankToEmpty(shot.getImagePath()));
        boolean voiceChanged = !Objects.equals(before.narration(), blankToEmpty(shot.getNarration()))
                || !Objects.equals(before.emotion(), blankToEmpty(shot.getEmotion()));

        if ((textChanged || visualChanged) && !shot.isImageUserSelected()) {
            shot.setImagePath(null);
            shot.setImageSourcePath(null);
            shot.setImageOrigin(null);
            shot.setSourceAssetKey(null);
            imageChanged = true;
        }
        if (imageChanged || visualChanged || promptChanged || durationChanged
                || !Objects.equals(before.sceneType(), blankToEmpty(shot.getSceneType()))
                || !Objects.equals(before.cameraMovement(), blankToEmpty(shot.getCameraMovement()))) {
            shot.setVideoPath(null);
            shot.setVideoFingerprint(null);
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
                               String narration, String subtitle, String emotion, String bgmStyle,
                               Integer duration, String sceneType, String transition, String cameraMovement,
                               String imagePath, String videoPath, String voicePath, String musicPath,
                               String shotType, String generationPrompt) {
        static SourceState from(Storyboard shot) {
            return new SourceState(shot.getSceneNo(), empty(shot.getCopywriting()),
                    empty(shot.getVisualPrompt()), empty(shot.getNarration()),
                    empty(shot.getSubtitle()), empty(shot.getEmotion()), empty(shot.getBgmStyle()), shot.getDuration(),
                    empty(shot.getSceneType()), empty(shot.getTransition()), empty(shot.getCameraMovement()),
                    empty(shot.getImagePath()), empty(shot.getVideoPath()),
                    empty(shot.getVoicePath()), empty(shot.getMusicPath()),
                    empty(shot.getShotType()), empty(shot.getGenerationPrompt()));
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
        requireIdleProject(project.getId());
        String sceneName = "scene_" + shot.getSceneNo() + "_library_" + java.util.UUID.randomUUID();
        String copied = ragAssetLibraryService.copyToProject(relativePath, project.getId(), sceneName);
        shot.setImagePath(copied);
        shot.setImageOrigin("REAL"); shot.setSourceAssetKey("rag:" + relativePath);
        shot.setImageSourcePath(copied);
        shot.setImageUserSelected(true);
        shot.setVideoPath(null);
        storyboardRepository.save(shot);
        project.setUpdatedAt(LocalDateTime.now());
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        projectRepository.save(project);
        assetCatalogService.markRagUsed(relativePath);
        saveCompliance("LICENSE", project.getId(), shot.getSceneNo(), relativePath, "",
                "已从本地 RAG 素材库替换画面，素材未审核");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("storyboardId", shot.getId());
        result.put("imageUrl", publicUrl(copied));
        result.put("imagePath", copied);
        return result;
    }

    @Transactional
    public Map<String, Object> replaceStoryboardWithAsset(Long storyboardId, Long assetId) throws Exception {
        Asset asset = assetCatalogService.requireSelectableImage(assetId);
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        Project project = shot.getProject() == null ? null : projectRepository.findById(shot.getProject().getId()).orElse(null);
        if (project == null) throw new IllegalArgumentException("分镜缺少项目信息");
        requireIdleProject(project.getId());

        Path source = Path.of(asset.getFilePath()).toAbsolutePath().normalize();
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? ".png" : name.substring(dot).toLowerCase(Locale.ROOT);
        Path dir = Paths.get("data", "projects", "p" + project.getId()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        Path target = dir.resolve("scene_" + shot.getSceneNo() + "_asset_" + assetId + extension);
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        shot.setImagePath(target.toString());
        shot.setImageOrigin(AssetProvenance.origin(asset)); shot.setSourceAssetKey(String.valueOf(assetId));
        shot.setImageSourcePath(target.toString());
        shot.setImageUserSelected(true);
        shot.setVideoPath(null);
        storyboardRepository.save(shot);
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        project.setUpdatedAt(LocalDateTime.now());
        projectRepository.save(project);
        assetCatalogService.markUploadedUsed(assetId);
        saveCompliance("LICENSE", project.getId(), shot.getSceneNo(), "asset:" + assetId, "",
                "已从素材库替换图片，性质：" + AssetProvenance.origin(asset)
                        + "，素材原有授权状态：" + (asset.getLicenseStatus() == null ? "PENDING" : asset.getLicenseStatus()));
        return Map.of("storyboardId", shot.getId(), "imageUrl", publicUrl(target.toString()),
                "imagePath", target.toString());
    }

    public Storyboard requireStoryboard(Long storyboardId) {
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在: " + storyboardId));
        if (shot.getProject() == null || shot.getProject().getId() == null) {
            throw new IllegalArgumentException("分镜缺少项目信息");
        }
        return shot;
    }

    public void requireIdleProject(Long projectId) {
        Thread owner = contentOperations.get(projectId);
        if (owner != null && owner != Thread.currentThread()) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "当前项目正在生成策划、文案或分镜，请等待完成");
        if (jobRepository.existsByProjectIdAndStatusIn(projectId, List.of("QUEUED", "PENDING", "RUNNING"))) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "当前项目正在生成或合成，请等待任务结束后再操作");
        }
    }

    public Map<String, Object> shotView(Project project, Storyboard shot) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", shot.getId());
        view.put("sceneNo", shot.getSceneNo());
        view.put("sceneType", shot.getSceneType());
        view.put("shotType", shot.getShotType() == null ? "正片" : shot.getShotType());
        view.put("generationPrompt", blankToEmpty(shot.getGenerationPrompt()));
        view.put("startTime", blankToEmpty(shot.getStartTime()));
        view.put("endTime", blankToEmpty(shot.getEndTime()));
        view.put("candidateImages", candidates(shot));
        view.put("transition", shot.getTransition());
        view.put("visualPrompt", shot.getVisualPrompt());
        view.put("cameraMovement", shot.getCameraMovement());
        view.put("copywriting", shot.getCopywriting() == null || shot.getCopywriting().isBlank()
                ? shot.getNarration() : shot.getCopywriting());
        view.put("narration", shot.getNarration());
        view.put("subtitle", shot.getSubtitle());
        view.put("emotion", shot.getEmotion());
        view.put("bgmStyle", shot.getBgmStyle());
        view.put("duration", shot.getDuration());
        view.put("voiceDurationSeconds", shot.getVoiceDurationSeconds());
        view.put("voiceSpeechEndSeconds", shot.getVoiceSpeechEndSeconds());
        view.put("renderedDurationSeconds", shot.getRenderedDurationSeconds());
        view.put("timingAdjustment", shot.getTimingAdjustment());
        view.put("timingWarning", shot.getTimingWarning());
        String imageUrl = publicUrl(shot.getImagePath());
        if (imageUrl.isBlank()) {
            imageUrl = String.valueOf(ragAssetLibraryService.toPublicUrl(shot.getImagePath()).get("url"));
        }
        view.put("imageUrl", imageUrl);
        view.put("videoUrl", publicUrl(shot.getVideoPath()));
        view.put("voiceUrl", publicUrl(shot.getVoicePath()));
        view.put("musicUrl", publicUrl(shot.getMusicPath()));
        view.put("imagePath", shot.getImagePath());
        view.put("imageOrigin", shot.getImageOrigin() == null ? "UNKNOWN" : shot.getImageOrigin());
        view.put("sourceAssetKey", shot.getSourceAssetKey());
        view.put("imageUserSelected", StoryboardImageSelection.isUserSelected(shot));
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
        if (copywritingSegments.size() != response.getStoryboard().size()) copywritingSegments = List.of();
        int index = 0;
        for (GenerateResponseDto.StoryboardShotDto dto : response.getStoryboard()) {
            Storyboard shot = new Storyboard();
            shot.setSceneNo(dto.getShotId());
            shot.setSceneType(dto.getSceneType());
            shot.setShotType(StoryboardTimeline.requireType(dto.getShotType()));
            shot.setGenerationPrompt(dto.getPrompt());
            shot.setStartTime(dto.getStartTime());
            shot.setEndTime(dto.getEndTime());
            try {
                shot.setCandidateImagesJson(new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(dto.getCandidateImages() == null ? List.of() : dto.getCandidateImages()));
            } catch (Exception e) { throw new IllegalArgumentException("阶段二候选图片格式无效", e); }
            shot.setVisualPrompt(dto.getVisualDescription());
            shot.setCameraMovement(dto.getCameraMovement());
            String shotCopywriting = dto.getCopywriting();
            if (shotCopywriting == null || shotCopywriting.isBlank()) {
                shotCopywriting = index < copywritingSegments.size()
                        ? copywritingSegments.get(index) : dto.getNarration();
            }
            shot.setCopywriting(shotCopywriting);
            shot.setNarration(dto.getNarration());
            shot.setTimingWarning(dto.getTimingWarning());
            shot.setSubtitle(subtitleFor(dto));
            shot.setTransition(dto.getTransition());
            shot.setEmotion(dto.getEmotion() == null || dto.getEmotion().isBlank()
                    ? emotionFor(project.getVideoStyle(), dto.getShotId() == null ? 0 : dto.getShotId() - 1)
                    : dto.getEmotion());
            shot.setBgmStyle(dto.getBgmStyle());
            shot.setDuration(dto.getDurationSeconds() == null
                    ? parseSeconds(dto.getDuration())
                    : Math.max(2, (int) Math.round(dto.getDurationSeconds())));
            shot.setImagePath(candidateImagePath(dto));
            shot.setImageSourcePath(shot.getImagePath());
            if (shot.getImagePath() != null && !shot.getImagePath().isBlank()) {
                boolean uploaded = isStage2Upload(Path.of(shot.getImagePath()));
                shot.setImageOrigin(uploaded ? "UNKNOWN" : "REAL");
                shot.setImageUserSelected(uploaded);
                if (uploaded) copyCandidateToProject(project, shot, Path.of(shot.getImagePath()));
            }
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
                    if ((absolute.startsWith(ragAssetLibraryService.getAssetRoot()) || isStage2Upload(absolute))
                            && Files.isRegularFile(absolute)) {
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

    private List<GenerateResponseDto.CandidateImageDto> candidates(Storyboard shot) {
        if (shot.getCandidateImagesJson() == null || shot.getCandidateImagesJson().isBlank()) return List.of();
        try {
            List<GenerateResponseDto.CandidateImageDto> items = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(shot.getCandidateImagesJson(), new com.fasterxml.jackson.core.type.TypeReference<List<GenerateResponseDto.CandidateImageDto>>() {});
            for (var item : items) {
                String local = item.getLocalPath();
                if (local != null && local.startsWith("user_uploads/")) item.setImageUrl("/stage2-materials/" + local.substring(13));
                else if (local != null && !local.isBlank()) item.setImageUrl("/rag-assets/" + (local.startsWith("img/") ? local.substring(4) : local));
            }
            return items;
        } catch (Exception e) { return List.of(); }
    }

    private boolean isStage2Upload(Path path) {
        return path.toAbsolutePath().normalize().startsWith(ragAssetLibraryService.getAssetRoot().resolveSibling("user_uploads"));
    }

    private void copyCandidateToProject(Project project, Storyboard shot, Path source) {
        try {
            Path base = Path.of("data", "projects", "p" + project.getId()).toAbsolutePath().normalize();
            Files.createDirectories(base);
            String name = source.getFileName().toString();
            String ext = name.lastIndexOf('.') < 0 ? ".png" : name.substring(name.lastIndexOf('.'));
            Path target = base.resolve("scene_" + shot.getSceneNo() + "_stage2_user_" + java.util.UUID.randomUUID() + ext);
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            shot.setImagePath(target.toString()); shot.setImageSourcePath(target.toString());
            shot.setSourceAssetKey("stage2:" + source.getFileName());
        } catch (java.io.IOException e) { throw new IllegalStateException("复制阶段二上传图片失败", e); }
    }

    @Transactional
    public Map<String, Object> selectCandidateImage(Long storyboardId, int index) {
        Storyboard shot = storyboardRepository.findById(storyboardId)
                .orElseThrow(() -> new IllegalArgumentException("分镜不存在"));
        Project project = shot.getProject(); requireIdleProject(project.getId());
        var items = candidates(shot);
        if (index < 0 || index >= items.size()) throw new IllegalArgumentException("候选图片不存在");
        var item = items.get(index);
        GenerateResponseDto.StoryboardShotDto dto = new GenerateResponseDto.StoryboardShotDto();
        dto.setCandidateImages(List.of(item));
        String resolved = candidateImagePath(dto);
        if (resolved == null) throw new IllegalArgumentException("候选图片文件缺失，请重新生成分镜或选择其他图片");
        Path source = Path.of(resolved);
        copyCandidateToProject(project, shot, source);
        shot.setImageUserSelected(true); shot.setImageOrigin(isStage2Upload(source) ? "UNKNOWN" : "REAL");
        shot.setVideoPath(null); shot.setVideoFingerprint(null);
        storyboardRepository.save(shot);
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        project.setUpdatedAt(LocalDateTime.now()); projectRepository.save(project);
        return shotView(project, shot);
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
        return VideoDurationSettings.seconds(duration);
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
        VideoOutputSettings output = VideoOutputSettings.from(project);
        item.put("aspectRatio", output.aspectRatio());
        item.put("outputResolution", output.resolution());
        item.put("fitMode", output.fitMode());
        var technical = VideoGenerationSettings.from(project);
        item.put("videoFps", technical.fps()); item.put("videoSteps", technical.steps()); item.put("videoSeed", technical.seed());
        item.put("contentNeedsStoryboard", Boolean.TRUE.equals(project.getContentNeedsStoryboard()));
        item.put("contentSavedAt", project.getContentSavedAt());
        item.put("contentGeneratedAt", project.getContentGeneratedAt());
        item.put("storyboardGeneratedAt", project.getStoryboardGeneratedAt());
        item.put("outputWidth", output.width());
        item.put("outputHeight", output.height());
        item.put("duration", project.getDuration());
        item.put("voiceProvider", project.getVoiceProvider() == null
                ? WorkbenchMediaOptionsService.EDGE : project.getVoiceProvider());
        item.put("voiceLanguage", VoiceLanguage.forProject(project));
        item.put("voiceName", project.getVoiceName() == null || project.getVoiceName().isBlank()
                ? EdgeVoiceCatalog.AUTO : project.getVoiceName());
        item.put("videoProvider", project.getVideoProvider() == null
                ? mediaOptionsService.videoForProject(project) : project.getVideoProvider());
        item.put("musicProvider", project.getMusicProvider() == null
                ? WorkbenchMediaOptionsService.NO_MUSIC : project.getMusicProvider());
        item.put("musicPrompt", project.getMusicPrompt());
        MusicMixSettings musicMix = MusicMixSettings.fromProject(project);
        item.put("musicVolumePercent", musicMix.volumePercent());
        item.put("musicDuckingEnabled", musicMix.duckingEnabled());
        item.put("musicUrl", publicUrl(project.getMusicPath()));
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
