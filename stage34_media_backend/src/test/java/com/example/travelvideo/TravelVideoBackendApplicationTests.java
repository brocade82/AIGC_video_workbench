package com.example.travelvideo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import com.example.travelvideo.repository.AssetUsageRepository;
import com.example.travelvideo.service.AssetCatalogService;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("demo")
@SpringBootTest(
		webEnvironment = SpringBootTest.WebEnvironment.NONE,
		properties = {
			"spring.datasource.url=jdbc:h2:mem:contexttest;MODE=MySQL;DB_CLOSE_DELAY=-1",
			"workbench.images.enabled=false", "workbench.asset-vector.enabled=false"
		})
class TravelVideoBackendApplicationTests {

    @Test
    void persistsVoiceSelectionAndRejectsInvalidChoicesBeforeSaving() {
        var request = new com.example.travelvideo.controller.WorkbenchController.WorkbenchCreateRequest();
        request.setTitle("固定声线保存测试"); request.setCity("杭州"); request.setTheme("自然风光");
        request.setDuration("30s"); request.setVoiceProvider("edge"); request.setVoiceLanguage("zh");
        request.setVoiceName("zh-CN-YunyangNeural"); request.setVideoProvider("local"); request.setGenerateScript(false);
        var detail = workbenchController.createProject(request);
        Long id = ((Number) detail.get("id")).longValue();
        assertEquals("zh-CN-YunyangNeural", projectRepository.findById(id).orElseThrow().getVoiceName());
        assertEquals("zh-CN-YunyangNeural", workbenchController.projectDetail(id).get("voiceName"));
        long before = projectRepository.count();
        request.setVoiceLanguage("en");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> workbenchController.createProject(request));
        assertEquals(before, projectRepository.count());
        request.setVoiceName("en-US-GuyNeural");
        detail = workbenchController.createProject(request);
        assertEquals("en-US-GuyNeural", detail.get("voiceName"));
        request.setVoiceLanguage("zh"); request.setVoiceProvider("xfyun"); request.setScriptOnly(true);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> workbenchController.createProject(request));
        request.setVoiceName(null); request.setVoiceProvider("edge");
        detail = workbenchController.createProject(request);
        assertEquals("auto", detail.get("voiceName"));
    }

    @Test
    void acceptsAndPersists480PForEveryAspectRatioWithoutCallingGenerationApis() {
        for (String ratio : List.of("16:9", "9:16", "1:1")) {
            var request = new com.example.travelvideo.controller.WorkbenchController.WorkbenchCreateRequest();
            request.setTitle("480P 输出保存测试"); request.setCity("杭州"); request.setTheme("自然风光");
            request.setDuration("15s"); request.setVoiceProvider("edge"); request.setVideoProvider("local");
            request.setGenerateScript(false); request.setAspectRatio(ratio); request.setOutputResolution("480P");
            var detail = workbenchController.createProject(request);
            Long id = ((Number) detail.get("id")).longValue();
            assertEquals("480P", projectRepository.findById(id).orElseThrow().getOutputResolution());
            var persisted = workbenchController.projectDetail(id);
            assertEquals("480P", persisted.get("outputResolution"));
            assertEquals("16:9".equals(ratio) ? 854 : 480, persisted.get("outputWidth"));
            assertEquals("9:16".equals(ratio) ? 854 : 480, persisted.get("outputHeight"));
        }
    }

	@Test
	void persistsRenderTimingWithoutReplacingStageTwoPlanAndReturnsOptionalFields() {
		Project project = new Project(); project.setTitle("旁白时长协调测试");
		project.setCity("杭州"); project.setDuration("90s");
		project = projectRepository.saveAndFlush(project);
		Storyboard shot = new Storyboard(); shot.setProject(project); shot.setSceneNo(1);
		shot.setShotType("正片"); shot.setDuration(6); shot.setStartTime("00:00"); shot.setEndTime("00:06");
		shot.setVoiceDurationSeconds(2.86); shot.setVoiceSpeechEndSeconds(2.274);
		shot.setRenderedDurationSeconds(2.92); shot.setTimingAdjustment("SHORTENED");
		shot.setTimingWarning("旁白短于计划镜头，已缩短过长尾段");
		shot = storyboardRepository.saveAndFlush(shot);
		var saved = storyboardRepository.findById(shot.getId()).orElseThrow();
		assertEquals(6, saved.getDuration()); assertEquals("00:06", saved.getEndTime());
		assertEquals(2.92, saved.getRenderedDurationSeconds());
		var detail = workbenchController.projectDetail(project.getId());
		var shots = (List<java.util.Map<String, Object>>) detail.get("storyboards");
		assertEquals(6, shots.get(0).get("duration"));
		assertEquals(2.92, shots.get(0).get("renderedDurationSeconds"));
		assertEquals("SHORTENED", shots.get(0).get("timingAdjustment"));
		assertEquals("90s", projectRepository.findById(project.getId()).orElseThrow().getDuration());
	}

	@Test
	void persistsSingleSceneTargetAndRecognizesQueuedJobs() {
		var job = new com.example.travelvideo.entity.Job();
		job.setProjectId(-71L); job.setJobType("WORKBENCH_SCENE_MEDIA"); job.setStoryboardId(-72L);
		job.setStatus("QUEUED"); job.setCurrentScene(2); job.setTotalScenes(3);
		jobRepository.saveAndFlush(job);
		var saved = jobRepository.findById(job.getId()).orElseThrow();
		assertEquals(-72L, saved.getStoryboardId()); assertEquals(2, saved.getCurrentScene());
		assertTrue(jobRepository.existsByProjectIdAndStatusIn(-71L, List.of("QUEUED", "PENDING", "RUNNING")));
		saved.setStatus("COMPLETED"); jobRepository.saveAndFlush(saved);
		org.junit.jupiter.api.Assertions.assertFalse(jobRepository.existsByProjectIdAndStatusIn(
				-71L, List.of("QUEUED", "PENDING", "RUNNING")));
	}

	@Test
	void persistsExactDurationAndEnglishChoiceAcrossProjectReload() {
		var request = new com.example.travelvideo.controller.WorkbenchController.WorkbenchCreateRequest();
		request.setTitle("45 秒英文配音测试"); request.setCity("杭州"); request.setTheme("自然风光");
		request.setDuration("45s"); request.setVoiceProvider("edge"); request.setVoiceLanguage("en");
		request.setVideoProvider("local"); request.setGenerateScript(false);
		var detail = workbenchController.createProject(request);
		Long id = ((Number) detail.get("id")).longValue();
		Project reloaded = projectRepository.findById(id).orElseThrow();
		assertEquals("45s", reloaded.getDuration()); assertEquals("en", reloaded.getVoiceLanguage());
		var returned = workbenchController.projectDetail(id);
		assertEquals("45s", returned.get("duration")); assertEquals("en", returned.get("voiceLanguage"));
		long before = projectRepository.count();
		request.setDuration("40s");
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
				() -> workbenchController.createProject(request));
		assertEquals(before, projectRepository.count());
	}

	@Autowired
	private com.example.travelvideo.controller.WorkbenchController workbenchController;

	@Test
	void createsProjectWithOutputSettingsAndRejectsUnsupportedRatio() {
		var request = new com.example.travelvideo.controller.WorkbenchController.WorkbenchCreateRequest();
		request.setTitle("画幅配置测试"); request.setCity("杭州"); request.setTheme("自然风光");
		request.setVoiceProvider("edge"); request.setVideoProvider("local"); request.setMusicProvider("none");
		request.setGenerateScript(false); request.setAspectRatio("9:16");
		request.setOutputResolution("1080P"); request.setFitMode("contain");
		var detail = workbenchController.createProject(request);
		assertEquals("9:16", detail.get("aspectRatio"));
		assertEquals(1080, detail.get("outputWidth")); assertEquals(1920, detail.get("outputHeight"));
		Project saved = projectRepository.findById(((Number) detail.get("id")).longValue()).orElseThrow();
		assertEquals("1080P", saved.getOutputResolution()); assertEquals("contain", saved.getFitMode());
		long before = projectRepository.count(); request.setAspectRatio("4:3");
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
				() -> workbenchController.createProject(request));
		assertEquals(before, projectRepository.count());
	}

	@Autowired
	private ProjectRepository projectRepository;

	@Autowired
	private StoryboardRepository storyboardRepository;

	@Autowired
	private com.example.travelvideo.repository.JobRepository jobRepository;

	@Test
	void persists2KAndExposesRealSceneProgressAfterReload() {
		var request = new com.example.travelvideo.controller.WorkbenchController.WorkbenchCreateRequest();
		request.setTitle("2K 和分镜进度测试"); request.setCity("杭州"); request.setTheme("自然风光");
		request.setVoiceProvider("edge"); request.setVideoProvider("local"); request.setMusicProvider("none");
		request.setGenerateScript(false); request.setAspectRatio("16:9"); request.setOutputResolution("2K");
		var detail = workbenchController.createProject(request);
		Long id = ((Number) detail.get("id")).longValue();
		assertEquals("2K", projectRepository.findById(id).orElseThrow().getOutputResolution());
		assertEquals(2560, detail.get("outputWidth")); assertEquals(1440, detail.get("outputHeight"));
		var job = new com.example.travelvideo.entity.Job();
		job.setProjectId(id); job.setJobType("WORKBENCH_MEDIA"); job.setStatus("RUNNING");
		job.setProgress(35); job.setCurrentScene(3); job.setTotalScenes(8); job.setScenePhase("VIDEO");
		job.setMessage("正在生成分镜视频"); jobRepository.saveAndFlush(job);
		var saved = jobRepository.findById(job.getId()).orElseThrow();
		assertEquals(3, saved.getCurrentScene()); assertEquals(8, saved.getTotalScenes());
		assertEquals("VIDEO", saved.getScenePhase());
		var row = workbenchController.listProjects().stream()
				.filter(item -> id.equals(item.get("id"))).findFirst().orElseThrow();
		var latest = (com.example.travelvideo.entity.Job) row.get("latestJob");
		assertEquals(job.getId(), latest.getId()); assertEquals(3, latest.getCurrentScene());
		assertEquals("RUNNING", latest.getStatus());
	}

	@Autowired
	private AssetCatalogService assetCatalogService;

	@Autowired
	private AssetUsageRepository assetUsageRepository;

	@Test
	void contextLoads() {
	}

	@Test
	void savesInitialMediaChoicesOnProject() {
		Project project = new Project();
		project.setTitle("服务选择测试");
		project.setVoiceProvider("edge");
		project.setVideoProvider("local");
		project.setMusicProvider("none");
		project.setMusicPrompt("轻柔古筝");
		project.setAspectRatio("9:16");
		project.setOutputResolution("1080P");
		project.setFitMode("contain");
		project.setSelectedAssetIds(List.of(11L, 12L));
		Long id = projectRepository.saveAndFlush(project).getId();
		Project saved = projectRepository.findById(id).orElseThrow();
		assertEquals("edge", saved.getVoiceProvider());
		assertEquals("local", saved.getVideoProvider());
		assertEquals("none", saved.getMusicProvider());
		assertEquals("轻柔古筝", saved.getMusicPrompt());
		assertEquals("9:16", saved.getAspectRatio());
		assertEquals("1080P", saved.getOutputResolution());
		assertEquals("contain", saved.getFitMode());
		assertEquals(List.of(11L, 12L), saved.getSelectedAssetIds());
	}

	@Test
	void recordsRecentRagUse() {
		assetCatalogService.markRagUsed("scenic/test.png");
		assertEquals(1L, assetUsageRepository.findById("rag:scenic/test.png").orElseThrow().getUseCount());
	}

	@Test
	void persistsUserSelectedImageAfterReload() {
		Project project = new Project();
		project.setTitle("分镜选图保存测试");
		project = projectRepository.saveAndFlush(project);
		Storyboard shot = new Storyboard();
		shot.setProject(project);
		shot.setSceneNo(1);
		shot.setImagePath("data/projects/p7/scene_1.png");
		shot.setImageUserSelected(true);
		shot.setImageSourcePath("data/projects/p7/original.png");
		shot.setImageOrigin("AI"); shot.setSourceAssetKey("19");
		shot.setCameraMovement("缓慢推进");
		Long id = storyboardRepository.saveAndFlush(shot).getId();

		Storyboard saved = storyboardRepository.findById(id).orElseThrow();
		assertEquals("data/projects/p7/scene_1.png", saved.getImagePath());
		assertTrue(saved.isImageUserSelected());
		assertEquals("data/projects/p7/original.png", saved.getImageSourcePath());
		assertEquals("缓慢推进", saved.getCameraMovement());
		assertEquals("AI", saved.getImageOrigin()); assertEquals("19", saved.getSourceAssetKey());
		assertTrue(storyboardRepository.existsBySourceAssetKey("19"));
	}

	@Autowired private com.example.travelvideo.repository.ImageGenerationJobRepository imageJobs;
	@Autowired private com.example.travelvideo.repository.ImageGenerationItemRepository imageItems;
	@Autowired private com.example.travelvideo.repository.AssetRepository assets;
	@Autowired private com.example.travelvideo.controller.WorkbenchImageController imageController;

	@Test void persistsImageJobsAndProvenanceAndDisablesUnconfiguredGeneration() {
		var options = imageController.options();
		assertTrue(((java.util.List<java.util.Map<String, Object>>) options.get("providers")).stream()
				.noneMatch(p -> Boolean.TRUE.equals(p.get("available"))));
		long before = imageJobs.count();
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> imageController.create(
				new com.example.travelvideo.controller.WorkbenchImageController.Create("comfyui-text-to-image", "西湖", "", 1024, 1024, 1, 1L)));
		assertEquals(before, imageJobs.count());
		var job = new com.example.travelvideo.entity.ImageGenerationJob(); job.setProvider("fixture"); job.setPrompt("图片");
		job.setWidth(64); job.setHeight(64); job.setTotal(1); job.setStatus("COMPLETED"); imageJobs.saveAndFlush(job);
		var asset = new com.example.travelvideo.entity.Asset(); asset.setName("AI 图片"); asset.setType("image");
		asset.setSourceType("generated"); asset.setImageOrigin("REAL"); asset.setGenerationJobId(job.getId());
		asset.setDescription("提示词"); asset.setIndexStatus("PENDING"); assets.saveAndFlush(asset);
		var item = new com.example.travelvideo.entity.ImageGenerationItem(); item.setJobId(job.getId());
		item.setImageNo(1); item.setSeed(100L); item.setAssetId(asset.getId()); item.setStatus("COMPLETED"); imageItems.saveAndFlush(item);
		assertEquals(asset.getId(), imageItems.findByJobIdOrderByImageNo(job.getId()).get(0).getAssetId());
		assertEquals("AI", com.example.travelvideo.service.AssetProvenance.origin(assets.findById(asset.getId()).orElseThrow()));
		assertEquals("COMPLETED", ((com.example.travelvideo.entity.ImageGenerationJob) imageController.detail(job.getId()).get("job")).getStatus());
	}

}
