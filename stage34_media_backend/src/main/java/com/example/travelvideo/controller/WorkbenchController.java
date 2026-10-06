package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.service.*;
import lombok.Data;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.awt.Desktop;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段五可视化工作台 REST API。
 */
@RestController
@RequestMapping("/api/workbench")
@CrossOrigin
public class WorkbenchController {

    private final ProjectRepository projectRepository;
    private final JobRepository jobRepository;
    private final WorkbenchProjectService projectService;
    private final WorkbenchMediaGenerationService mediaGenerationService;
    private final RealMediaGenerationService realMediaGenerationService;
    private final WorkbenchMediaOptionsService mediaOptionsService;
    private final WorkbenchMusicService musicService;
    private final WorkbenchMusicUpdateService musicUpdateService;
    private final VideoService videoService;
    private final RagAssetLibraryService ragAssetLibraryService;
    private final AssetCatalogService assetCatalogService;
    private final SafetyService safetyService;
    private final FfmpegLocatorService ffmpegLocatorService;
    private final WenlvAIProvider wenlvAIProvider;
    private final Object generationSubmissionLock = new Object();

    public WorkbenchController(
            ProjectRepository projectRepository,
            JobRepository jobRepository,
            WorkbenchProjectService projectService,
            WorkbenchMediaGenerationService mediaGenerationService,
            VideoService videoService,
            RagAssetLibraryService ragAssetLibraryService,
            FfmpegLocatorService ffmpegLocatorService,
            WenlvAIProvider wenlvAIProvider,
            RealMediaGenerationService realMediaGenerationService,
            WorkbenchMediaOptionsService mediaOptionsService,
            WorkbenchMusicService musicService,
            AssetCatalogService assetCatalogService,
            SafetyService safetyService,
            WorkbenchMusicUpdateService musicUpdateService) {
        this.projectRepository = projectRepository;
        this.jobRepository = jobRepository;
        this.projectService = projectService;
        this.mediaGenerationService = mediaGenerationService;
        this.videoService = videoService;
        this.ragAssetLibraryService = ragAssetLibraryService;
        this.ffmpegLocatorService = ffmpegLocatorService;
        this.wenlvAIProvider = wenlvAIProvider;
        this.realMediaGenerationService = realMediaGenerationService;
        this.mediaOptionsService = mediaOptionsService;
        this.musicService = musicService;
        this.assetCatalogService = assetCatalogService;
        this.safetyService = safetyService;
        this.musicUpdateService = musicUpdateService;
    }

    @GetMapping("/media-options")
    public Map<String, Object> mediaOptions() {
        return mediaOptionsService.options();
    }

    @GetMapping("/projects")
    public List<Map<String, Object>> listProjects() {
        return projectService.listProjects();
    }

    @PostMapping("/projects")
    public Map<String, Object> createProject(@RequestBody WorkbenchCreateRequest request) {
        safetyService.requireSafe("项目标题", request.getTitle(), false);
        safetyService.requireSafe("城市", request.getCity(), false);
        safetyService.requireSafe("目的地", request.getDestination(), false);
        safetyService.requireSafe("景区", request.getScenicSpot(), false);
        safetyService.requireSafe("用户输入", request.getCustomMaterials(), false);
        safetyService.requireSafe("项目主题", request.getTheme(), false);
        safetyService.requireSafe("目标受众", request.getTargetAudience(), false);
        safetyService.requireSafe("视频风格", request.getVideoStyle(), false);
        safetyService.requireSafe("项目说明", request.getDescription(), false);
        safetyService.requireSafe("背景音乐提示词", request.getMusicPrompt(), false);
        List<Long> selectedAssetIds = request.getSelectedAssetIds() == null
                ? List.of() : request.getSelectedAssetIds().stream().distinct().toList();
        assetCatalogService.requireReviewedImages(selectedAssetIds);
        Project project = new Project();
        new com.example.travelvideo.service.VideoOutputSettings(request.getAspectRatio(),
                request.getOutputResolution(), request.getFitMode()).apply(project);
        project.setTitle(emptyToNull(request.getTitle()));
        project.setDestination(first(request.getDestination(), request.getCity()));
        project.setCity(request.getCity());
        project.setScenicSpot(request.getScenicSpot());
        project.setTheme(WorkbenchThemePolicy.requireGeneratable(request.getTheme()));
        project.setTargetAudience(request.getTargetAudience());
        project.setVideoStyle(request.getVideoStyle());
        project.setDuration(com.example.travelvideo.service.VideoDurationSettings.normalize(request.getDuration()));
        project.setVoiceProvider(request.isScriptOnly() ? mediaOptionsService.scriptVoiceChoice(request.getVoiceProvider()) : mediaOptionsService.validateVoice(request.getVoiceProvider()));
        project.setVoiceLanguage(request.isScriptOnly() ? VoiceLanguage.normalize(request.getVoiceLanguage()) : mediaOptionsService.validateVoiceLanguage(project.getVoiceProvider(), request.getVoiceLanguage()));
        project.setVoiceName(mediaOptionsService.validateVoiceName(project.getVoiceProvider(), project.getVoiceLanguage(), request.getVoiceName()));
        project.setVideoProvider(request.isScriptOnly() ? mediaOptionsService.scriptVideoChoice(request.getVideoProvider()) : mediaOptionsService.validateVideo(request.getVideoProvider()));
        VideoGenerationSettings.of(request.getVideoFps(), request.getVideoSteps(), request.getVideoSeed()).apply(project);
        project.setMusicProvider(request.isScriptOnly() ? mediaOptionsService.scriptMusicChoice(request.getMusicProvider()) : mediaOptionsService.validateMusic(request.getMusicProvider()));
        project.setMusicPrompt(emptyToNull(request.getMusicPrompt()));
        project.setCustomMaterials(request.getCustomMaterials());
        project.setSelectedAssetIds(new ArrayList<>(selectedAssetIds));
        project.setDescription(request.getDescription());
        project.setStatus("CREATED");

        boolean hasShots = request.getStoryboards() != null && !request.getStoryboards().isEmpty();
        Project saved = projectService.createAndMaybeGenerate(project, request.isGenerateScript() && !hasShots);
        if (hasShots) {
            projectService.saveShots(saved.getId(), request.getStoryboards());
            saved = projectRepository.findById(saved.getId()).orElse(saved);
        }
        return projectService.projectDetail(saved.getId());
    }

    @GetMapping("/projects/{projectId}")
    public Map<String, Object> projectDetail(@PathVariable Long projectId) {
        return projectService.projectDetail(projectId);
    }

    @PutMapping("/projects/{projectId}/music-mix")
    public Map<String, Object> updateMusicMix(@PathVariable Long projectId,
                                             @RequestBody MusicMixRequest request) {
        synchronized (generationSubmissionLock) {
            projectService.requireIdleProject(projectId);
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
            if (request.musicVolumePercent() == null || request.musicDuckingEnabled() == null) {
                throw new IllegalArgumentException("请提供背景音乐音量和旁白压低设置");
            }
            MusicMixSettings previous = MusicMixSettings.fromProject(project);
            MusicMixSettings next = new MusicMixSettings(project.getMusicProvider(),
                    request.musicVolumePercent(), request.musicDuckingEnabled());
            project.setMusicVolumePercent(next.volumePercent());
            project.setMusicDuckingEnabled(next.duckingEnabled());
            if (!previous.equals(next) && Boolean.TRUE.equals(project.getResultVideoReady())) {
                project.setRenderOutdated(true);
            }
            projectRepository.saveAndFlush(project);
            return projectService.projectDetail(projectId);
        }
    }

    public record MusicMixRequest(Integer musicVolumePercent, Boolean musicDuckingEnabled) { }

    @PutMapping("/projects/{projectId}/content")
    public Map<String, Object> saveContent(@PathVariable Long projectId, @RequestBody ContentRequest request) {
        synchronized (generationSubmissionLock) {
            projectService.saveContent(projectId, request.title(), request.contentPlan(), request.copywriting(), request.originalRequirements());
            return projectService.projectDetail(projectId);
        }
    }
    public record ContentRequest(String title, Map<String, Object> contentPlan, String copywriting, String originalRequirements) { }

    @PostMapping("/projects/{projectId}/content/copywriting")
    public Map<String, Object> generateCopywriting(@PathVariable Long projectId) {
        projectService.generateCopywriting(projectId);
        return projectService.projectDetail(projectId);
    }
    @PostMapping("/projects/{projectId}/content/storyboard")
    public Map<String, Object> generateFromSavedContent(@PathVariable Long projectId) {
        projectService.regenerateStoryboard(projectId, true);
        return projectService.projectDetail(projectId);
    }
    @PutMapping("/projects/{projectId}/video-settings")
    public Map<String, Object> saveVideoSettings(@PathVariable Long projectId, @RequestBody VideoSettingsRequest request) {
        synchronized (generationSubmissionLock) {
            projectService.saveVideoSettings(projectId, VideoGenerationSettings.of(request.videoFps(), request.videoSteps(), request.videoSeed()));
            return projectService.projectDetail(projectId);
        }
    }
    public record VideoSettingsRequest(Integer videoFps, Integer videoSteps, Long videoSeed) { }

    @DeleteMapping("/projects/{projectId}")
    public Map<String, String> deleteProject(@PathVariable Long projectId) {
        projectService.deleteProjectDeep(projectId);
        return Map.of("message", "项目已删除");
    }

    @PostMapping("/projects/{projectId}/regenerate-storyboard")
    public Map<String, Object> regenerateStoryboard(@PathVariable Long projectId) {
        Project project = projectService.regenerateStoryboard(projectId);
        return projectService.projectDetail(project.getId());
    }

    @PutMapping("/storyboards/{storyboardId}")
    public Storyboard updateStoryboard(@PathVariable Long storyboardId, @RequestBody Storyboard patch) {
        return projectService.updateStoryboard(storyboardId, patch);
    }

    @PostMapping("/storyboards/{storyboardId}/replacement")
    public void replaceStoryboardMedia(@PathVariable Long storyboardId) {
        throw new ResponseStatusException(HttpStatus.CONFLICT,
                "直接上传替换已关闭；请先上传到素材库，再按素材 ID 替换");
    }

    @PostMapping("/storyboards/{storyboardId}/asset")
    public Map<String, Object> useStoryboardAsset(@PathVariable Long storyboardId,
                                                    @RequestBody Map<String, Long> body) throws Exception {
        Long assetId = body.get("assetId");
        if (assetId == null) throw new IllegalArgumentException("缺少素材 ID");
        return projectService.replaceStoryboardWithAsset(storyboardId, assetId);
    }

    @PutMapping("/projects/{projectId}/storyboards")
    public Map<String, Object> saveStoryboards(
            @PathVariable Long projectId,
            @RequestBody List<Map<String, Object>> shots) {
        projectService.saveShots(projectId, shots);
        return projectService.projectDetail(projectId);
    }

    @PostMapping("/storyboards/{storyboardId}/library-asset")
    public Map<String, Object> useLibraryAsset(
            @PathVariable Long storyboardId,
            @RequestBody Map<String, String> body) throws Exception {
        String relative = body.get("relativePath");
        if (relative == null || relative.isBlank()) {
            String url = body.get("url");
            if (url != null && url.startsWith("/rag-assets/")) {
                relative = url.substring("/rag-assets/".length());
            }
        }
        if (relative == null || relative.isBlank()) {
            throw new IllegalArgumentException("缺少素材 relativePath");
        }
        return projectService.replaceStoryboardImage(storyboardId, relative);
    }

    @PostMapping("/storyboards/{storyboardId}/candidate-image")
    public Map<String, Object> selectCandidateImage(@PathVariable Long storyboardId,
                                                   @RequestBody Map<String, Integer> body) {
        if (body.get("index") == null) throw new IllegalArgumentException("请选择候选图片");
        return projectService.selectCandidateImage(storyboardId, body.get("index"));
    }

    @PostMapping("/projects/{projectId}/generate-media")
    public Job generateMedia(@PathVariable Long projectId) {
        synchronized (generationSubmissionLock) {
            projectService.requireIdleProject(projectId);
            projectService.requireSafeProject(projectId);
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
            assetCatalogService.requireAuthorizedImages(project.getSelectedAssetIds());
            mediaOptionsService.voiceForProject(project);
            String videoProvider = mediaOptionsService.videoForProject(project);
            mediaOptionsService.musicForProject(project);
            Job job = newJob(projectId, "WORKBENCH_MEDIA");
            jobRepository.saveAndFlush(job);
            if (mediaOptionsService.isGeneratedVideo(videoProvider)) {
                realMediaGenerationService.generateFullMedia(projectId, job.getId(), videoProvider);
            } else {
                mediaGenerationService.generateForProject(projectId, job.getId());
            }
            return job;
        }
    }

    @PostMapping("/storyboards/{storyboardId}/generate-video")
    public Job generateStoryboardVideo(@PathVariable Long storyboardId) {
        synchronized (generationSubmissionLock) {
            Storyboard shot = projectService.requireStoryboard(storyboardId);
            Long projectId = shot.getProject().getId();
            projectService.requireIdleProject(projectId);
            projectService.requireSafeProject(projectId);
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
            String videoProvider = mediaOptionsService.videoForProject(project);
            if (!mediaOptionsService.isGeneratedVideo(videoProvider)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "当前项目使用图片合成，请点击“更新成片”；单镜头视频需要图生视频服务");
            }
            mediaOptionsService.voiceForProject(project);
            Job job = newJob(projectId, "WORKBENCH_SCENE_MEDIA");
            job.setStoryboardId(storyboardId);
            job.setCurrentScene(shot.getSceneNo());
            job.setScenePhase("IMAGE");
            job.setMessage("等待生成第 " + shot.getSceneNo() + " 个分镜视频");
            jobRepository.saveAndFlush(job);
            realMediaGenerationService.generateStoryboardMedia(projectId, storyboardId, job.getId(), videoProvider);
            return job;
        }
    }

    @PostMapping("/projects/{projectId}/render")
    public Job render(@PathVariable Long projectId) {
        synchronized (generationSubmissionLock) {
            projectService.requireIdleProject(projectId);
            projectService.requireSafeProject(projectId);
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
            projectService.requireExistingMedia(projectId,
                    mediaOptionsService.isGeneratedVideo(project.getVideoProvider()));
            musicService.requireExisting(project);
            Job job = newJob(projectId, "WORKBENCH_VIDEO_RENDER");
            jobRepository.saveAndFlush(job);
            videoService.render(projectId, job.getId());
            return job;
        }
    }

    @PostMapping("/projects/{projectId}/music")
    public Job updateMusic(@PathVariable Long projectId, @RequestBody MusicUpdateRequest request) {
        synchronized (generationSubmissionLock) {
            projectService.requireIdleProject(projectId);
            projectService.requireSafeProject(projectId);
            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new IllegalArgumentException("项目不存在: " + projectId));
            String provider = mediaOptionsService.validateMusic(request.getMusicProvider());
            String prompt = request.getMusicPrompt() == null ? "" : request.getMusicPrompt().trim();
            if (prompt.length() > 300) throw new IllegalArgumentException("背景音乐描述不能超过 300 个字符");
            safetyService.requireSafe("背景音乐描述", prompt, false);
            projectService.requireExistingMedia(projectId,
                    mediaOptionsService.isGeneratedVideo(project.getVideoProvider()));
            Job job = newJob(projectId, "WORKBENCH_MUSIC_UPDATE");
            job.setScenePhase("MUSIC");
            job.setMessage("等待更新背景音乐并合成成片");
            jobRepository.saveAndFlush(job);
            musicUpdateService.update(projectId, job.getId(), provider, prompt);
            return job;
        }
    }

    @Data
    public static class MusicUpdateRequest {
        private String musicProvider;
        private String musicPrompt;
    }

    @GetMapping("/jobs/{jobId}")
    public Job job(@PathVariable Long jobId) {
        return jobRepository.findById(jobId).orElseThrow();
    }

    @GetMapping("/projects/{projectId}/jobs")
    public List<Job> jobs(@PathVariable Long projectId) {
        return jobRepository.findByProjectIdOrderByIdDesc(projectId);
    }

    @GetMapping("/projects/{projectId}/video/download")
    public ResponseEntity<Resource> downloadVideo(@PathVariable Long projectId) {
        File video = resolveResultVideo(projectId);
        if (video == null || !video.exists()) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new FileSystemResource(video);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=project_" + projectId + "_final.mp4")
                .contentType(MediaType.parseMediaType("video/mp4"))
                .body(resource);
    }

    @GetMapping("/projects/{projectId}/video/open-local")
    public Map<String, String> openLocalVideo(@PathVariable Long projectId) throws Exception {
        File video = resolveResultVideo(projectId);
        if (video == null || !video.exists()) {
            throw new IllegalArgumentException("成片文件不存在，请先重新合成");
        }

        String player = localPlayer();
        if (player != null) {
            new ProcessBuilder(player, video.getAbsolutePath()).start();
            return Map.of("message", "已使用本机媒体播放器打开成片");
        }

        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(video);
                return Map.of("message", "已调用本机默认播放器打开成片");
            }
        } catch (Exception ignored) {
            // 服务端 headless 或无桌面支持时改用 Windows 文件关联方式打开
        }

        ProcessBuilder opener = new ProcessBuilder(
                "cmd.exe", "/c", "start", "", video.getAbsolutePath());
        opener.start();
        return Map.of("message", "已调用本机默认播放器打开成片");
    }

    private String localPlayer() {
        List<String> candidates = List.of(
                "C:\\Program Files\\Windows Media Player\\wmplayer.exe",
                "C:\\Program Files (x86)\\Windows Media Player\\wmplayer.exe");
        for (String candidate : candidates) {
            if (new File(candidate).exists()) {
                return candidate;
            }
        }
        return null;
    }

    private File resolveResultVideo(Long projectId) {
        Project project = projectRepository.findById(projectId).orElseThrow();
        if (project.getResultVideoPath() != null) {
            File direct = new File(project.getResultVideoPath());
            if (direct.exists()) {
                return direct;
            }
        }
        List<Job> jobs = jobRepository.findByProjectIdOrderByIdDesc(projectId);
        for (Job item : jobs) {
            if ("COMPLETED".equals(item.getStatus()) && item.getResultPath() != null
                    && item.getResultPath().endsWith(".mp4")) {
                File candidate = new File(item.getResultPath());
                if (candidate.exists()) {
                    return candidate;
                }
            }
        }
        return null;
    }

    @GetMapping("/library/images")
    public List<Map<String, Object>> libraryImages(
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "scenic", required = false) String scenic,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "limit", defaultValue = "120") int limit) {
        return ragAssetLibraryService.list(category, scenic, q, limit);
    }

    @GetMapping("/system/status")
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "ok");
        result.put("service", "travel-video-workbench");
        result.put("ffmpegAvailable", ffmpegLocatorService.findFfmpeg() != null);
        result.put("textEngineOnline", wenlvAIProvider.healthCheck());
        result.put("projects", projectRepository.count());
        result.put("modules", List.of("workbench", "assets", "watermark", "safety", "video"));
        return result;
    }

    @GetMapping("/options")
    public Map<String, Object> options() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("cities", List.of("杭州", "宁波", "温州", "嘉兴", "湖州", "绍兴",
                "金华", "衢州", "舟山", "台州", "丽水"));
        data.put("scenicSpots", List.of("西湖", "雁荡山", "乌镇", "西塘古镇", "普陀山", "神仙居",
                "天台山", "仙都", "江郎山", "横店影视城", "南浔古镇",
                "西溪国家湿地公园", "千岛湖", "台州府城", "云和梯田"));
        data.put("themes", WorkbenchThemePolicy.AVAILABLE_THEMES);
        data.put("targetAudiences", List.of("年轻人", "家庭亲子", "老年人", "游客", "商务"));
        data.put("videoStyles", List.of("大气磅礴", "唯美抒情", "活泼快剪", "纪实人文", "科技感"));
        data.put("durations", com.example.travelvideo.service.VideoDurationSettings.choices());
        Map<String, Object> result = new HashMap<>();
        result.put("code", 0);
        result.put("data", data);
        return result;
    }

    private Job newJob(Long projectId, String type) {
        Job job = new Job();
        job.setProjectId(projectId);
        job.setJobType(type);
        job.setStatus("QUEUED");
        job.setProgress(0);
        job.setMessage("等待启动");
        job.setTotalScenes(projectService.storyboardCount(projectId));
        job.setScenePhase("PREPARE");
        return job;
    }

    private String first(String a, String b) {
        return a == null || a.isBlank() ? b : a;
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    @Data
    public static class WorkbenchCreateRequest {
        private String title;
        private String destination;
        private String city;
        private String scenicSpot;
        private String theme;
        private String targetAudience;
        private String videoStyle;
        private String duration;
        private String voiceProvider;
        private String voiceLanguage;
        private String voiceName;
        private String videoProvider;
        private String aspectRatio;
        private String outputResolution;
        private String fitMode;
        private Integer videoFps;
        private Integer videoSteps;
        private Long videoSeed;
        private String musicProvider;
        private String musicPrompt;
        private String customMaterials;
        private List<Long> selectedAssetIds = new ArrayList<>();
        private String description;
        private boolean generateScript = true;
        private boolean scriptOnly;
        private List<Map<String, Object>> storyboards = new ArrayList<>();
    }
}
