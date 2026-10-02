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
		properties = "spring.datasource.url=jdbc:h2:mem:contexttest;MODE=MySQL;DB_CLOSE_DELAY=-1")
class TravelVideoBackendApplicationTests {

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
		shot.setCameraMovement("缓慢推进");
		Long id = storyboardRepository.saveAndFlush(shot).getId();

		Storyboard saved = storyboardRepository.findById(id).orElseThrow();
		assertEquals("data/projects/p7/scene_1.png", saved.getImagePath());
		assertTrue(saved.isImageUserSelected());
		assertEquals("data/projects/p7/original.png", saved.getImageSourcePath());
		assertEquals("缓慢推进", saved.getCameraMovement());
	}

}
