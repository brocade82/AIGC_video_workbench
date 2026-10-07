package com.example.travelvideo.service;

import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkbenchProjectServiceTest {

    @Test
    void activeMediaJobBlocksEditsAndWholeStoryboardRebuild() {
        when(jobRepository.existsByProjectIdAndStatusIn(7L, List.of("QUEUED", "PENDING", "RUNNING")))
                .thenReturn(true);
        WorkbenchProjectService service = projectService();
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.saveShots(7L, List.of(Map.of("copywriting", "西湖"))));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.regenerateStoryboard(7L));
        verify(projectRepository, never()).findById(any());
        verify(storyboardRepository, never()).save(any());
    }

    @Test
    void heritageThemeReachesNewStage2RatherThanRetirementBan() {
        Project project = new Project();
        project.setId(7L);
        project.setTheme("非遗文化");
        project.setCity("金华");
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));

        // 未设置阶段二响应的模拟客户端会报错，但应已调用生成接口。
        assertThrows(RuntimeException.class, () -> projectService().regenerateStoryboard(7L));
        verify(wenlvAIProvider).generateFullStoryboard(
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), eq("zh"));
    }

    @Test
    void saveShotsRejectsHighRiskContentBeforeDatabaseWrite() {
        assertThrows(IllegalArgumentException.class, () -> projectService().saveShots(7L,
                List.of(Map.of("copywriting", "赌博宣传", "visualPrompt", "西湖"))));
        verify(projectRepository, never()).findById(any());
    }

    @Test
    void saveShotsRejectsClientSuppliedMediaPath() {
        Project project = new Project();
        project.setId(7L);
        Storyboard shot = existingShot(project, 11L, "文案", "画面", "台词",
                "data/projects/p7/scene_1.png", "", "");
        Map<String, Object> payload = new HashMap<>(editedShot(11L, "文案", "画面", "台词", shot));
        payload.put("imagePath", "data/projects/other/foreign.png");
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        assertThrows(IllegalArgumentException.class, () -> projectService().saveShots(7L, List.of(payload)));
    }

    @Mock ProjectRepository projectRepository;
    @Mock StoryboardRepository storyboardRepository;
    @Mock JobRepository jobRepository;
    @Mock ComplianceRecordRepository complianceRecordRepository;
    @Mock WenlvAIProvider wenlvAIProvider;
    @Mock DemoStoryboardService demoStoryboardService;
    @Mock WorkbenchMediaOptionsService mediaOptionsService;
    @Mock AssetCatalogService assetCatalogService;

    @ParameterizedTest
    @CsvSource({"15s,zh", "45s,en", "75s,zh"})
    void mapsStage2V2ShotsAndCandidateImageIntoWorkbench(String duration, String voiceLanguage) throws Exception {
        Path imageRoot = Path.of("../stage2_text_engine/zj_wenlv_rag/assets/img")
                .toAbsolutePath().normalize();
        Path candidateImage;
        try (var paths = Files.walk(imageRoot.resolve("pexels"))) {
            candidateImage = paths.filter(Files::isRegularFile).findFirst().orElseThrow();
        }
        RagAssetLibraryService ragAssets = new RagAssetLibraryService(imageRoot.toString());
        WorkbenchProjectService service = new WorkbenchProjectService(
                projectRepository, storyboardRepository, jobRepository,
                complianceRecordRepository, wenlvAIProvider, demoStoryboardService,
                ragAssets, assetCatalogService, mediaOptionsService, new SafetyService(), false);

        Project project = new Project();
        project.setId(7L);
        project.setCity("杭州");
        project.setScenicSpot("西湖");
        project.setTheme("自然风光");
        project.setTargetAudience("年轻人");
        project.setVideoStyle("唯美抒情");
        project.setDuration(duration);
        project.setVoiceLanguage(voiceLanguage);

        GenerateResponseDto response = new GenerateResponseDto();
        response.setTitle("西湖晨雾");
        response.setCopywriting("这是顶层完整文案，不应覆盖任一逐镜文案");
        response.setStoryboard(List.of(
                shot(1, "晨雾初起。", "晨雾初起。", "Mist rises.", "轻柔", 8, candidateImage),
                shot(2, "游船划过。", "游船划过。", "A boat glides by.", "温暖", 7, candidateImage)));

        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of());
        when(storyboardRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(wenlvAIProvider.generateFullStoryboard(
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), eq(voiceLanguage)))
                .thenReturn(response);

        service.regenerateStoryboard(7L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Storyboard>> captor = ArgumentCaptor.forClass(List.class);
        verify(storyboardRepository).saveAll(captor.capture());
        List<Storyboard> saved = captor.getValue();

        assertEquals(2, saved.size());
        assertEquals("晨雾初起。", saved.get(0).getCopywriting());
        assertEquals("游船划过。", saved.get(1).getCopywriting());
        assertEquals("晨雾初起。||Mist rises.", saved.get(0).getSubtitle());
        assertEquals("轻柔", saved.get(0).getEmotion());
        assertEquals("古筝与轻柔弦乐", saved.get(0).getBgmStyle());
        assertEquals("15s".equals(duration) ? 8 : "45s".equals(duration) ? 23 : 38,
                saved.get(0).getDuration());
        assertEquals(VideoDurationSettings.seconds(duration), saved.stream().mapToInt(Storyboard::getDuration).sum());
        assertEquals("en".equals(voiceLanguage) ? "Mist rises." : "晨雾初起。", saved.get(0).getNarration());
        assertEquals(candidateImage.toString(), saved.get(0).getImagePath());
        assertTrue(String.valueOf(ragAssets.toPublicUrl(candidateImage.toString()).get("url"))
                .startsWith("/rag-assets/pexels/"));
        assertEquals("SCRIPT_READY", project.getStatus());
    }

    @Test
    void deserializesStage2V2ResponseWithExtendedFields() throws Exception {
        String json = """
                {
                  "schema_version":"2.0",
                  "total_duration_seconds":15,
                  "title":"西湖晨雾",
                  "storyboard":[{
                    "shot_id":1,
                    "duration_seconds":15,
                    "copywriting":"晨雾初起。",
                    "transition":"dissolve",
                    "camera_movement":"缓慢推进",
                    "candidate_images":[{
                      "local_path":"img/pexels/西湖/example.jpeg",
                      "abs_path":"D:/assets/example.jpeg",
                      "image_url":"/assets/img/pexels/西湖/example.jpeg",
                      "score":0.62
                    }]
                  }],
                  "rag_sources":[{
                    "source_id":"rag-001",
                    "material_name":"西湖",
                    "scene_type":"景区推荐",
                    "snippet":"世界文化遗产",
                    "source_uri":"material://西湖",
                    "score":0.44
                  }]
                }
                """;

        GenerateResponseDto parsed = new ObjectMapper().readValue(json, GenerateResponseDto.class);
        assertEquals("晨雾初起。", parsed.getStoryboard().get(0).getCopywriting());
        assertEquals("img/pexels/西湖/example.jpeg",
                parsed.getStoryboard().get(0).getCandidateImages().get(0).getLocalPath());
        assertEquals(0.62,
                parsed.getStoryboard().get(0).getCandidateImages().get(0).getScore());
    }

    @Test
    void savingEditedShotInvalidatesOnlyDependentGeneratedMedia() {
        Project project = new Project();
        project.setId(7L);
        project.setDescription("用户确认的完整文案/shot/第二段完整文案");
        project.setVideoStyle("唯美抒情");
        project.setResultVideoReady(true);
        Storyboard shot = existingShot(project, 11L, "旧文案", "旧画面", "旧台词",
                "data/projects/p7/scene_1.png", "data/projects/p7/scene_1_api.mp4",
                "data/projects/p7/scene_1_voice.wav");
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        WorkbenchProjectService service = projectService();
        service.saveShots(7L, List.of(editedShot(11L, "新文案", "新画面", "新台词", shot)));

        assertEquals(11L, shot.getId());
        assertEquals("用户确认的完整文案/shot/第二段完整文案", project.getDescription());
        assertNull(shot.getImagePath());
        assertNull(shot.getVideoPath());
        assertNull(shot.getVoicePath());
        assertTrue(project.getRenderOutdated());
        verify(storyboardRepository, never()).deleteAll(anyList());
    }

    @Test
    void savingEditedShotKeepsUserSelectedImageAndVoice() {
        Project project = new Project();
        project.setId(7L);
        project.setVideoStyle("唯美抒情");
        String image = "data/projects/p7/scene_1_library.jpg";
        String voice = "data/projects/p7/scene_1_custom_voice_123.wav";
        Storyboard shot = existingShot(project, 11L, "旧文案", "旧画面", "旧台词",
                image, "data/projects/p7/scene_1_api.mp4", voice);
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        projectService().saveShots(7L, List.of(editedShot(11L, "新文案", "新画面", "新台词", shot)));

        assertEquals(image, shot.getImagePath());
        assertEquals(voice, shot.getVoicePath());
        assertNull(shot.getVideoPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "data/projects/p7/scene_1_asset_42.jpg",
            "data/projects/p7/selected_asset_42_scene_1.png"
    })
    void uploadedImageRemainsSelectedAfterSavingAndPreparingProjectImage(String selectedImage) {
        Project project = new Project();
        project.setId(7L);
        project.setVideoStyle("唯美抒情");
        Storyboard shot = existingShot(project, 11L, "旧文案", "旧画面", "台词",
                selectedImage, "data/projects/p7/scene_1_api.mp4", "");
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        projectService().saveShots(7L, List.of(editedShot(11L, "新文案", "新画面", "台词", shot)));

        assertEquals(selectedImage, shot.getImagePath());
        assertTrue(shot.isImageUserSelected());
        assertNull(shot.getVideoPath());

        // 媒体生成会将选图转换到统一路径；下一次编辑仍必须保留它。
        String preparedImage = "data/projects/p7/scene_1.png";
        shot.setImagePath(preparedImage);
        shot.setVideoPath("data/projects/p7/scene_1_api.mp4");
        projectService().saveShots(7L, List.of(editedShot(11L, "再次修改", "再次修改画面", "台词", shot)));

        assertEquals(preparedImage, shot.getImagePath());
        assertTrue(shot.isImageUserSelected());
        assertNull(shot.getVideoPath());
    }

    @Test
    void singleShotUpdateKeepsPersistedSelectedImage() {
        Project project = new Project();
        project.setId(7L);
        project.setDescription("独立保存的完整文案/shot/不能被逐镜编辑覆盖");
        Storyboard shot = existingShot(project, 11L, "文案", "旧画面", "台词",
                "data/projects/p7/scene_1.png", "data/projects/p7/scene_1_api.mp4", "");
        shot.setImageUserSelected(true);
        when(storyboardRepository.findById(11L)).thenReturn(Optional.of(shot));
        when(storyboardRepository.save(shot)).thenReturn(shot);
        Storyboard patch = new Storyboard();
        patch.setVisualPrompt("新画面");
        patch.setCopywriting("新的逐镜文案");

        projectService().updateStoryboard(11L, patch);

        assertEquals("data/projects/p7/scene_1.png", shot.getImagePath());
        assertTrue(shot.isImageUserSelected());
        assertNull(shot.getVideoPath());
        assertEquals("独立保存的完整文案/shot/不能被逐镜编辑覆盖", project.getDescription());
    }

    @Test
    void changingOnlyNarrationKeepsExistingVisualMedia() {
        Project project = new Project();
        project.setId(7L);
        project.setVideoStyle("唯美抒情");
        String image = "data/projects/p7/scene_1.png";
        String video = "data/projects/p7/scene_1_api.mp4";
        Storyboard shot = existingShot(project, 11L, "文案", "画面", "旧台词",
                image, video, "data/projects/p7/scene_1_voice.wav");
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        projectService().saveShots(7L, List.of(editedShot(11L, "文案", "画面", "新台词", shot)));

        assertEquals(image, shot.getImagePath());
        assertEquals(video, shot.getVideoPath());
        assertNull(shot.getVoicePath());
    }

    @Test
    void unchangedShotDoesNotMarkExistingVideoOutdatedForNullPaths() {
        Project project = new Project();
        project.setId(7L);
        project.setVideoStyle("唯美抒情");
        project.setResultVideoReady(true);
        Storyboard shot = existingShot(project, 11L, "文案", "画面", "台词",
                "data/projects/p7/scene_1.png", "", "data/projects/p7/scene_1_voice.wav");
        Map<String, Object> payload = new HashMap<>(editedShot(11L, "文案", "画面", "台词", shot));
        payload.put("musicPath", "");
        shot.setVideoPath(null);
        shot.setMusicPath(null);
        when(projectRepository.findById(7L)).thenReturn(Optional.of(project));
        when(storyboardRepository.findByProjectIdOrderBySceneNo(7L)).thenReturn(List.of(shot));

        projectService().saveShots(7L, List.of(payload));

        assertTrue(shot.getVideoPath().isBlank());
        assertEquals(false, project.getRenderOutdated());
    }

    private WorkbenchProjectService projectService() {
        return new WorkbenchProjectService(projectRepository, storyboardRepository, jobRepository,
                complianceRecordRepository, wenlvAIProvider, demoStoryboardService,
                ragAssetLibraryService(), assetCatalogService, mediaOptionsService, new SafetyService(), false);
    }

    private RagAssetLibraryService ragAssetLibraryService() {
        return new RagAssetLibraryService("../stage2_text_engine/zj_wenlv_rag/assets/img");
    }

    private Storyboard existingShot(Project project, Long id, String copywriting, String visual,
                                    String narration, String image, String video, String voice) {
        Storyboard shot = new Storyboard();
        shot.setId(id);
        shot.setProject(project);
        shot.setSceneNo(1);
        shot.setSceneType("中景");
        shot.setTransition("切");
        shot.setCopywriting(copywriting);
        shot.setVisualPrompt(visual);
        shot.setNarration(narration);
        shot.setSubtitle(narration);
        shot.setEmotion("温暖");
        shot.setDuration(5);
        shot.setImagePath(image);
        shot.setVideoPath(video);
        shot.setVoicePath(voice);
        return shot;
    }

    private Map<String, Object> editedShot(Long id, String copywriting, String visual,
                                            String narration, Storyboard previous) {
        return Map.ofEntries(
                Map.entry("id", id), Map.entry("sceneNo", 1),
                Map.entry("sceneType", "中景"), Map.entry("transition", "切"),
                Map.entry("copywriting", copywriting), Map.entry("visualPrompt", visual),
                Map.entry("narration", narration), Map.entry("subtitle", narration),
                Map.entry("emotion", "温暖"), Map.entry("duration", 5),
                Map.entry("imagePath", previous.getImagePath()),
                Map.entry("videoPath", previous.getVideoPath()),
                Map.entry("voicePath", previous.getVoicePath()));
    }

    private GenerateResponseDto.StoryboardShotDto shot(
            int id, String copywriting, String subtitleZh, String subtitleEn,
            String emotion, double duration, Path candidateImage) {
        GenerateResponseDto.CandidateImageDto candidate = new GenerateResponseDto.CandidateImageDto();
        candidate.setAbsPath(candidateImage.toString());
        candidate.setLocalPath("img/pexels/" + candidateImage.getFileName());

        GenerateResponseDto.StoryboardShotDto shot = new GenerateResponseDto.StoryboardShotDto();
        shot.setShotId(id);
        shot.setSceneType("远景");
        shot.setVisualDescription("西湖晨雾与游船");
        shot.setCopywriting(copywriting);
        shot.setNarration(subtitleZh);
        shot.setSubtitleZh(subtitleZh);
        shot.setSubtitleEn(subtitleEn);
        shot.setEmotion(emotion);
        shot.setBgmStyle("古筝与轻柔弦乐");
        shot.setDurationSeconds(duration);
        shot.setTransition("dissolve");
        shot.setCandidateImages(List.of(candidate));
        return shot;
    }
}
