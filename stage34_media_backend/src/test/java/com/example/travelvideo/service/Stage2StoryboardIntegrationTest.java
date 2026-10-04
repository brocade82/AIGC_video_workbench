package com.example.travelvideo.service;

import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Stage2StoryboardIntegrationTest {
    Path root;
    @BeforeEach void createWorkspaceTemp() throws Exception {
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "stage2-integration-");
    }
    @AfterEach void cleanWorkspaceTemp() throws Exception {
        assertTrue(root.startsWith(Path.of("target").toAbsolutePath().normalize()));
        try (var paths = Files.walk(root)) { for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
    }
    private WorkbenchProjectService service(ProjectRepository projects, StoryboardRepository shots,
                                             WenlvAIProvider stage2) {
        return new WorkbenchProjectService(projects, shots, mock(JobRepository.class), mock(ComplianceRecordRepository.class),
                stage2, mock(DemoStoryboardService.class), new RagAssetLibraryService(root.resolve("assets/img").toString()),
                mock(AssetCatalogService.class), mock(WorkbenchMediaOptionsService.class), new SafetyService(), false);
    }
    private Project project(long id) {
        var p = new Project(); p.setId(id); p.setCity("杭州"); p.setTheme("非遗文化"); p.setDuration("30s"); p.setVideoStyle("唯美抒情");
        return p;
    }
    @Test void mapsNewRolesPromptsUploadsAndAvoidsWholeScriptFallback() throws Exception {
        Path image = root.resolve("assets/user_uploads/images/fixture.png");
        Files.createDirectories(image.getParent()); Files.write(image, new byte[2048]);
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        long id = -Math.abs(System.nanoTime()); var project = project(id);
        var response = new GenerateResponseDto(); response.setTitle("西湖"); response.setCopywriting("第一段\n第二段");
        var candidate = new GenerateResponseDto.CandidateImageDto(); candidate.setAbsPath(image.toString());
        candidate.setLocalPath("user_uploads/images/fixture.png"); candidate.setSource("user"); candidate.setImageUrl("/user_uploads/images/fixture.png");
        var opening = new GenerateResponseDto.StoryboardShotDto(); opening.setShotId(1); opening.setShotType("片头");
        opening.setDurationSeconds(3.0); opening.setNarration("西湖开场"); opening.setSubtitleZh("西湖开场"); opening.setSubtitleEn("West Lake");
        opening.setPrompt("ink wash title card"); opening.setCandidateImages(List.of(candidate));
        var ending = new GenerateResponseDto.StoryboardShotDto(); ending.setShotId(2); ending.setShotType("片尾");
        ending.setDurationSeconds(27.0); ending.setNarration("欢迎来杭州"); ending.setPrompt("cinematic closing card");
        response.setStoryboard(List.of(opening, ending));
        when(projects.findById(id)).thenReturn(Optional.of(project));
        when(shots.findByProjectIdOrderBySceneNo(id)).thenReturn(List.of());
        when(stage2.generateFullStoryboard(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(response);
        var service = service(projects, shots, stage2);
        Path generated = Path.of("data/projects/p" + id).toAbsolutePath().normalize();
        assertFalse(Files.exists(generated));
        try {
            service.regenerateStoryboard(id);
            var captor = org.mockito.ArgumentCaptor.forClass(List.class); verify(shots).saveAll(captor.capture());
            Storyboard saved = (Storyboard) captor.getValue().get(0);
            assertEquals("片头", saved.getShotType()); assertEquals("ink wash title card", saved.getGenerationPrompt());
            assertEquals("西湖开场", saved.getCopywriting()); assertEquals("西湖开场||West Lake", saved.getSubtitle());
            assertEquals("00:00", saved.getStartTime()); assertEquals("00:03", saved.getEndTime());
            assertEquals("UNKNOWN", saved.getImageOrigin()); assertTrue(saved.isImageUserSelected());
            assertNotEquals(image.toString(), saved.getImagePath());
            Files.delete(image); assertTrue(Files.isRegularFile(Path.of(saved.getImagePath())), "共享素材删除不应破坏已有项目");
            assertTrue(String.valueOf(service.shotView(project, saved).get("candidateImages")).contains("stage2-materials"));
        } finally {
            assertTrue(generated.startsWith(Path.of("data/projects").toAbsolutePath().normalize()));
            if (Files.exists(generated)) try (var paths = Files.walk(generated)) { for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        }
    }
    @Test void editingEnglishPromptInvalidatesVideoKeepsImageAndUpdatesTimeline() {
        var project = project(7); project.setResultVideoReady(true);
        var shot = new Storyboard(); shot.setId(11L); shot.setProject(project); shot.setSceneNo(1);
        shot.setShotType("片头"); shot.setGenerationPrompt("old title"); shot.setDuration(3);
        shot.setImagePath("saved.png"); shot.setVideoPath("old.mp4"); shot.setImageUserSelected(true);
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class);
        when(projects.findById(7L)).thenReturn(Optional.of(project)); when(shots.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));
        var body = new HashMap<String,Object>(); body.put("id",11L); body.put("shotType","片尾"); body.put("generationPrompt","new closing card"); body.put("duration",5);
        service(projects, shots, mock(WenlvAIProvider.class)).saveShots(7L, List.of(body));
        assertNull(shot.getVideoPath()); assertEquals("saved.png", shot.getImagePath()); assertEquals("00:05", shot.getEndTime());
        assertTrue(project.getRenderOutdated());
    }
    @Test void jsonContractPreservesPexelsCreditsAndTimecodes() throws Exception {
        var response = new ObjectMapper().readValue("""
                {"title":"西湖","storyboard":[{"shot_id":1,"shot_type":"片头","prompt":"ink wash","start_time":"00:00","end_time":"00:03",
                "candidate_images":[{"source":"pexels","photographer":"Fixture photographer","photographer_url":"https://example.com/photographer","image_url":"/assets/img/example.png"}]}]}
                """, GenerateResponseDto.class);
        var shot = response.getStoryboard().get(0);
        assertEquals("片头", shot.getShotType()); assertEquals("00:03", shot.getEndTime());
        assertEquals("Fixture photographer", shot.getCandidateImages().get(0).getPhotographer());
        String publicJson = new ObjectMapper().writeValueAsString(shot.getCandidateImages());
        assertTrue(publicJson.contains("image_url")); assertTrue(publicJson.contains("photographer_url"));
    }
}
