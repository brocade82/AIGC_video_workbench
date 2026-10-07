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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Stage2StoryboardIntegrationTest {
    @Test void copywritingUsesSavedPlanAndDoesNotReplaceShots() throws Exception {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var project = project(17); project.setTitle("用户片名"); project.setDescription("已保存的原文案");
        project.setContentPlanJson("{\"core_angle\":\"家庭慢游\",\"key_elements\":[\"湖畔\"]}");
        var response = new GenerateResponseDto(); response.setGenerationMode("copywriting"); response.setTitle("湖畔时光");
        response.setCopywriting("为家人保留一段慢时光。"); response.setContentPlan(new ObjectMapper().readTree(project.getContentPlanJson()));
        when(projects.findById(17L)).thenReturn(Optional.of(project));
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                any(),isNull(),eq("用户片名"),eq("copywriting"))).thenAnswer(invocation -> {
                    assertEquals("家庭慢游", ((com.fasterxml.jackson.databind.JsonNode) invocation.getArgument(9)).path("core_angle").asText());
                    return response;
                });
        service(projects, shots, stage2).generateCopywriting(17L);
        assertEquals(response.getCopywriting(), project.getDescription()); assertTrue(project.getContentNeedsStoryboard());
        verifyNoInteractions(shots);
    }

    @Test void oldStage2CannotSilentlyReplaceSavedContentAndEmptyCopyDoesNotCallApi() {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var project = project(18); project.setTitle("用户片名"); project.setDescription("用户已经保存的完整文案");
        when(projects.findById(18L)).thenReturn(Optional.of(project));
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                isNull(),eq(project.getDescription()),eq("用户片名"),eq("storyboard"))).thenReturn(new GenerateResponseDto());
        var service = service(projects, shots, stage2);
        assertTrue(assertThrows(RuntimeException.class, () -> service.regenerateStoryboard(18L,true)).getMessage().contains("更新并重启阶段二"));
        verifyNoInteractions(shots); assertEquals("用户已经保存的完整文案", project.getDescription());
        reset(stage2); project.setDescription("");
        assertThrows(RuntimeException.class, () -> service.regenerateStoryboard(18L,true)); verifyNoInteractions(stage2);
    }

    @Test void otherRequestsCannotEditAProjectDuringContentGeneration() throws Exception {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var project = project(19); project.setTitle("用户片名");
        when(projects.findById(19L)).thenReturn(Optional.of(project));
        var started = new java.util.concurrent.CountDownLatch(1); var finish = new java.util.concurrent.CountDownLatch(1);
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                isNull(),isNull(),eq("用户片名"),eq("copywriting"))).thenAnswer(invocation -> {
                    started.countDown(); assertTrue(finish.await(5, java.util.concurrent.TimeUnit.SECONDS));
                    var response = new GenerateResponseDto(); response.setGenerationMode("copywriting"); response.setTitle("新标题"); response.setCopywriting("新的完整文案");
                    response.setContentPlan(new ObjectMapper().readTree("{\"core_angle\":\"城市慢游\"}"));
                    return response;
                });
        var service = service(projects,shots,stage2); var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var future = executor.submit(() -> service.generateCopywriting(19L));
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(409, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> service.requireIdleProject(19L)).getStatusCode().value());
            finish.countDown(); future.get(5, java.util.concurrent.TimeUnit.SECONDS);
            service.requireIdleProject(19L);
        } finally { finish.countDown(); executor.shutdownNow(); }
    }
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

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"{}", "null", "{\"core_angle\":\"  \",\"emotional_tone\":\"\",\"key_elements\":[\"\"],\"narrative_rhythm\":\"\",\"style_notes\":\"\"}"})
    void emptyPlanningDoesNotSkipStage2PlanningAndGeneratedPlanIsSaved(String savedPlan) throws Exception {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var p = project(85); p.setTitle("用户片名"); p.setDescription("原有完整文案");
        p.setContentPlanJson(savedPlan == null || savedPlan.isEmpty() ? null : savedPlan);
        when(projects.findById(85L)).thenReturn(Optional.of(p));
        var response = new GenerateResponseDto(); response.setGenerationMode("copywriting");
        response.setTitle("杭州慢游"); response.setCopywriting("新的完整文案");
        response.setContentPlan(new ObjectMapper().readTree("{\"core_angle\":\"丝线串起杭州\",\"emotional_tone\":\"温暖\",\"key_elements\":[\"西湖\"],\"narrative_rhythm\":\"递进\",\"style_notes\":\"自然光\"}"));
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                isNull(),isNull(),eq("用户片名"),eq("copywriting"))).thenReturn(response);
        var service = service(projects,shots,stage2);
        var archive = new GenerationArchiveService(root.toString());
        org.springframework.test.util.ReflectionTestUtils.setField(service,"generationArchive",archive);
        service.generateCopywriting(85L);
        assertEquals("丝线串起杭州", new ObjectMapper().readTree(p.getContentPlanJson()).path("core_angle").asText());
        assertEquals("新的完整文案", p.getDescription());
        assertNotNull(p.getContentSavedAt()); assertEquals(p.getContentSavedAt(), p.getContentGeneratedAt());
        assertNull(p.getStoryboardGeneratedAt()); assertTrue(p.getContentNeedsStoryboard());
        assertEquals(p.getContentArchiveId(), archive.list(85L,null,"STAGE2",false).get(0).get("id"));
        verifyNoInteractions(shots);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"{}", "null", "{\"core_angle\":\"\",\"key_elements\":[],\"style_notes\":\" \"}"})
    void emptyGeneratedPlanningCannotEraseExistingValidPlanning(String generatedPlan) throws Exception {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var p = project(86); p.setTitle("用户片名");
        p.setContentPlanJson("{\"core_angle\":\"家庭慢游\",\"key_elements\":[\"湖畔\"],\"style_notes\":\"暖色调\"}");
        var previous = new ObjectMapper().readTree(p.getContentPlanJson());
        when(projects.findById(86L)).thenReturn(Optional.of(p));
        var response = new GenerateResponseDto(); response.setGenerationMode("copywriting"); response.setTitle("新片名"); response.setCopywriting("新的完整文案");
        response.setContentPlan(generatedPlan == null || generatedPlan.isEmpty() ? null : new ObjectMapper().readTree(generatedPlan));
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                any(),isNull(),anyString(),eq("copywriting"))).thenReturn(response);
        service(projects,shots,stage2).generateCopywriting(86L);
        assertEquals(previous, new ObjectMapper().readTree(p.getContentPlanJson()));
        verifyNoInteractions(shots);
    }

    @Test void generationWithoutAnyValidPlanFailsBeforeReplacingSavedContent() {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var p = project(87); p.setTitle("用户片名"); p.setDescription("已确认的完整文案");
        when(projects.findById(87L)).thenReturn(Optional.of(p));
        var response = new GenerateResponseDto(); response.setGenerationMode("copywriting"); response.setTitle("无效的新片名"); response.setCopywriting("不应保存的文案");
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                isNull(),isNull(),anyString(),eq("copywriting"))).thenReturn(response);
        assertTrue(assertThrows(RuntimeException.class,()->service(projects,shots,stage2).generateCopywriting(87L)).getMessage().contains("未返回有效内容策划"));
        assertEquals("已确认的完整文案",p.getDescription()); assertEquals("用户片名",p.getTitle());
        assertNull(p.getContentSavedAt()); assertNull(p.getContentGeneratedAt());
        verify(projects,never()).save(any()); verifyNoInteractions(shots);
    }

    @Test void generatingSavedStoryboardsKeepsFullCopyAndPreservesNonblankPlanFields() throws Exception {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var p = project(88); p.setTitle("用户片名"); p.setDescription("确认的完整文案/shot/第二段");
        p.setContentPlanJson("{\"core_angle\":\"家庭慢游\",\"style_notes\":\"暖色调\"}");
        var copyTime = java.time.LocalDateTime.of(2026,10,5,20,23); p.setContentGeneratedAt(copyTime);
        when(projects.findById(88L)).thenReturn(Optional.of(p));
        var response = new GenerateResponseDto(); response.setGenerationMode("storyboard");
        response.setTitle("不应替换用户片名"); response.setCopywriting("不应替换完整文案");
        response.setContentPlan(new ObjectMapper().readTree("{\"core_angle\":\"\",\"style_notes\":\"\",\"emotional_tone\":\"温暖\"}"));
        var shot = new GenerateResponseDto.StoryboardShotDto(); shot.setShotId(1); shot.setDurationSeconds(30.0);
        shot.setVisualDescription("西湖晨雾"); shot.setNarration("湖畔的慢生活"); response.setStoryboard(List.of(shot));
        when(stage2.generateFullStoryboard(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),eq("zh"),
                any(),eq(p.getDescription()),eq(p.getTitle()),eq("storyboard"))).thenReturn(response);
        var service = service(projects,shots,stage2); var archive = new GenerationArchiveService(root.toString());
        org.springframework.test.util.ReflectionTestUtils.setField(service,"generationArchive",archive);
        service.regenerateStoryboard(88L,true);
        assertEquals("用户片名",p.getTitle()); assertEquals("确认的完整文案/shot/第二段",p.getDescription());
        var saved = new ObjectMapper().readTree(p.getContentPlanJson());
        assertEquals("家庭慢游",saved.path("core_angle").asText()); assertEquals("暖色调",saved.path("style_notes").asText());
        assertEquals("温暖",saved.path("emotional_tone").asText()); assertFalse(p.getContentNeedsStoryboard());
        assertEquals(copyTime,p.getContentGeneratedAt()); assertNotNull(p.getStoryboardGeneratedAt());
        assertEquals(p.getStage2ArchiveId(),p.getContentArchiveId());
        assertEquals(p.getStage2ArchiveId(),archive.list(88L,null,"STAGE2",false).get(0).get("id"));
        verify(shots).saveAll(anyList());
    }

    @Test void savingSemanticallyUnchangedEmptyPlanDoesNotMarkStoryboardsOutdated() {
        var projects = mock(ProjectRepository.class); var shots = mock(StoryboardRepository.class); var stage2 = mock(WenlvAIProvider.class);
        var p = project(89); p.setTitle("用户片名"); p.setDescription("完整文案"); p.setContentNeedsStoryboard(false);
        p.setContentPlanJson("{\"core_angle\":\"\",\"key_elements\":[]}");
        when(projects.findById(89L)).thenReturn(Optional.of(p));
        service(projects,shots,stage2).saveContent(89L,p.getTitle(),Map.of("core_angle"," ","key_elements",List.of()),p.getDescription(),"");
        assertEquals("{}",p.getContentPlanJson()); assertFalse(p.getContentNeedsStoryboard());
        assertNotNull(p.getContentSavedAt()); verifyNoInteractions(shots,stage2);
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
        when(stage2.generateFullStoryboard(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), eq("zh"))).thenReturn(response);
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
