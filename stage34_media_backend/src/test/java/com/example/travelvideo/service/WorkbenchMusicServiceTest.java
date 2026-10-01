package com.example.travelvideo.service;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.config.XfyunTtsConfigProperties;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WorkbenchMusicProvider;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkbenchMusicServiceTest {
    @Test
    void noMusicNeverCallsPlatformAndClearsOldTrack() throws Exception {
        RecordingProvider provider = new RecordingProvider();
        Project project = new Project();
        project.setMusicProvider(WorkbenchMediaOptionsService.NO_MUSIC);
        project.setMusicPath("old-music.wav");
        Storyboard shot = new Storyboard();
        shot.setMusicPath("old-music.wav");
        WorkbenchMusicService service = new WorkbenchMusicService(
                new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                        new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "demo", List.of(provider)),
                mock(ProjectRepository.class), mock(StoryboardRepository.class), new FileValidationService());

        service.prepare(project, List.of(shot), Path.of("target"));

        assertEquals(0, provider.calls);
        assertNull(project.getMusicPath());
        assertNull(shot.getMusicPath());
    }

    @Test
    void retryReusesTrackAndChangedStyleRequiresNewGeneration() throws Exception {
        Path projectDir = Files.createTempDirectory(Path.of("target"), "music-test-");
        try {
            RecordingProvider provider = new RecordingProvider();
            StoryboardRepository shots = mock(StoryboardRepository.class);
            Project project = new Project();
            project.setId(17L);
            project.setDuration("30s");
            project.setMusicProvider(provider.id());
            Storyboard shot = new Storyboard();
            shot.setBgmStyle("古筝，舒缓");
            shot.setDuration(6);
            List<Storyboard> scenes = List.of(shot);
            when(shots.findByProjectIdOrderBySceneNo(17L)).thenReturn(scenes);

            WorkbenchMusicService service = new WorkbenchMusicService(
                    new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                            new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "demo", List.of(provider)),
                    mock(ProjectRepository.class), shots, new FileValidationService());

            service.prepare(project, scenes, projectDir);
            assertEquals(1, provider.calls);
            assertTrue(shot.getMusicPath().endsWith("background_music.wav"));
            provider.configured = false;
            service.prepare(project, scenes, projectDir);
            assertEquals(1, provider.calls);
            service.requireExisting(project);

            shot.setBgmStyle("钢琴，轻快");
            assertThrows(IllegalArgumentException.class, () -> service.requireExisting(project));
            assertThrows(IllegalArgumentException.class,
                    () -> service.prepare(project, scenes, projectDir));
            provider.configured = true;
            service.prepare(project, scenes, projectDir);
            assertEquals(2, provider.calls);
        } finally {
            Files.deleteIfExists(projectDir.resolve("background_music.wav"));
            Files.deleteIfExists(projectDir);
        }
    }

    private static class RecordingProvider implements WorkbenchMusicProvider {
        int calls;
        boolean configured = true;

        @Override public String id() { return "test-music"; }
        @Override public String label() { return "测试音乐"; }
        @Override public boolean isConfigured() { return configured; }

        @Override
        public void generate(String prompt, int durationSeconds, Path outputPath) throws Exception {
            calls++;
            assertEquals(30, durationSeconds);
            byte[] silence = new byte[32_000];
            AudioFormat format = new AudioFormat(16_000, 16, 1, true, false);
            try (AudioInputStream audio = new AudioInputStream(
                    new ByteArrayInputStream(silence), format, silence.length / format.getFrameSize())) {
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, outputPath.toFile());
            }
        }
    }
}
