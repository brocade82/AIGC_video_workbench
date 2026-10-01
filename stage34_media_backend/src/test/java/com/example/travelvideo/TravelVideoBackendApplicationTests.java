package com.example.travelvideo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.AssetUsageRepository;
import com.example.travelvideo.service.AssetCatalogService;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("demo")
@SpringBootTest(
		webEnvironment = SpringBootTest.WebEnvironment.NONE,
		properties = "spring.datasource.url=jdbc:h2:mem:contexttest;MODE=MySQL;DB_CLOSE_DELAY=-1")
class TravelVideoBackendApplicationTests {

	@Autowired
	private ProjectRepository projectRepository;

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
		project.setSelectedAssetIds(List.of(11L, 12L));
		Long id = projectRepository.saveAndFlush(project).getId();
		Project saved = projectRepository.findById(id).orElseThrow();
		assertEquals("edge", saved.getVoiceProvider());
		assertEquals("local", saved.getVideoProvider());
		assertEquals("none", saved.getMusicProvider());
		assertEquals("轻柔古筝", saved.getMusicPrompt());
		assertEquals(List.of(11L, 12L), saved.getSelectedAssetIds());
	}

	@Test
	void recordsRecentRagUse() {
		assetCatalogService.markRagUsed("scenic/test.png");
		assertEquals(1L, assetUsageRepository.findById("rag:scenic/test.png").orElseThrow().getUseCount());
	}

}
