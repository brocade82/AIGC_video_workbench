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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkbenchProjectServiceTest {

    @Mock ProjectRepository projectRepository;
    @Mock StoryboardRepository storyboardRepository;
    @Mock JobRepository jobRepository;
    @Mock ComplianceRecordRepository complianceRecordRepository;
    @Mock WenlvAIProvider wenlvAIProvider;
    @Mock DemoStoryboardService demoStoryboardService;
    @Mock WorkbenchMediaOptionsService mediaOptionsService;

    @Test
    void mapsStage2V2ShotsAndCandidateImageIntoWorkbench() throws Exception {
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
                ragAssets, mediaOptionsService, false);

        Project project = new Project();
        project.setId(7L);
        project.setCity("杭州");
        project.setScenicSpot("西湖");
        project.setTheme("自然风光");
        project.setTargetAudience("年轻人");
        project.setVideoStyle("唯美抒情");
        project.setDuration("15s");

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
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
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
        assertEquals(8, saved.get(0).getDuration());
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
        shot.setDurationSeconds(duration);
        shot.setTransition("dissolve");
        shot.setCandidateImages(List.of(candidate));
        return shot;
    }
}
