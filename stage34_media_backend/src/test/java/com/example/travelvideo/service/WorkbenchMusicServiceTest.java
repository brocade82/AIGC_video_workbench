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
import org.junit.jupiter.api.io.TempDir;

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
    @TempDir Path temp;

    @Test void switchingProvidersOnlyReplacesMusicAndNoneRemovesExtraTrack() throws Exception {
        RecordingProvider first = new RecordingProvider();
        RecordingProvider second = new RecordingProvider(); second.providerId = "another-music";
        Project project = new Project(); project.setId(11L); project.setDuration("30s");
        project.setMusicProvider(first.id()); project.setMusicPrompt("古筝"); project.setResultVideoReady(true);
        Storyboard shot = new Storyboard(); shot.setVideoPath("same-video.mp4"); shot.setVoicePath("same-voice.wav");
        var repository = mock(StoryboardRepository.class);
        when(repository.findByProjectIdOrderBySceneNo(11L)).thenReturn(List.of(shot));
        var service = new WorkbenchMusicService(new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of(first, second)),
                mock(ProjectRepository.class), repository, new FileValidationService());
        service.prepare(project, List.of(shot), temp);
        String oldTrack = project.getMusicPath(); byte[] oldAudio = Files.readAllBytes(Path.of(oldTrack));
        service.replace(project, List.of(shot), temp, second.id(), "轻柔钢琴");
        assertEquals(second.id(), project.getMusicProvider()); assertEquals("轻柔钢琴", project.getMusicPrompt());
        assertEquals(1, first.calls); assertEquals(1, second.calls);
        assertEquals(project.getMusicPath(), shot.getMusicPath());
        assertTrue(project.getRenderOutdated()); service.requireExisting(project);
        assertTrue(!oldTrack.equals(project.getMusicPath())); assertTrue(Files.exists(Path.of(oldTrack)));
        assertTrue(java.util.Arrays.equals(oldAudio, Files.readAllBytes(Path.of(oldTrack))));
        service.replace(project, List.of(shot), temp, second.id(), "轻柔钢琴");
        assertEquals(1, second.calls);
        service.replace(project, List.of(shot), temp, "none", "");
        assertNull(project.getMusicPath()); assertNull(shot.getMusicPath());
        assertEquals("same-video.mp4", shot.getVideoPath()); assertEquals("same-voice.wav", shot.getVoicePath());
        assertEquals(1, first.calls); assertEquals(1, second.calls);
    }

    @Test void failedSwitchPreservesOriginalSelectionAudioAndRenderState() throws Exception {
        RecordingProvider first = new RecordingProvider();
        RecordingProvider failing = new RecordingProvider(); failing.providerId = "failing-music"; failing.fail = true;
        Project project = new Project(); project.setDuration("30s"); project.setMusicProvider(first.id());
        project.setMusicPrompt("古筝"); project.setResultVideoReady(true);
        Storyboard shot = new Storyboard();
        var service = new WorkbenchMusicService(new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of(first, failing)),
                mock(ProjectRepository.class), mock(StoryboardRepository.class), new FileValidationService());
        service.prepare(project, List.of(shot), temp); project.setRenderOutdated(false);
        String originalPath = project.getMusicPath(); String fingerprint = project.getMusicFingerprint();
        byte[] audio = Files.readAllBytes(Path.of(originalPath));
        assertThrows(java.io.IOException.class,
                () -> service.replace(project, List.of(shot), temp, failing.id(), "钢琴"));
        assertEquals(first.id(), project.getMusicProvider()); assertEquals("古筝", project.getMusicPrompt());
        assertEquals(fingerprint, project.getMusicFingerprint()); assertEquals(originalPath, project.getMusicPath());
        assertEquals(originalPath, shot.getMusicPath()); assertEquals(false, project.getRenderOutdated());
        assertTrue(java.util.Arrays.equals(audio, Files.readAllBytes(Path.of(originalPath))));
        try (var paths = Files.list(temp)) { assertEquals(1, paths.count()); }
    }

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
            project.setMusicVolumePercent(150);
            project.setMusicDuckingEnabled(false);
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
        String providerId = "test-music";
        boolean fail;

        @Override public String id() { return providerId; }
        @Override public String label() { return "测试音乐"; }
        @Override public boolean isConfigured() { return configured; }

        @Override
        public void generate(String prompt, int durationSeconds, Path outputPath) throws Exception {
            calls++;
            assertEquals(30, durationSeconds);
            if (fail) {
                Files.writeString(outputPath, "incomplete audio");
                throw new java.io.IOException("模拟平台失败");
            }
            byte[] silence = new byte[32_000];
            AudioFormat format = new AudioFormat(16_000, 16, 1, true, false);
            try (AudioInputStream audio = new AudioInputStream(
                    new ByteArrayInputStream(silence), format, silence.length / format.getFrameSize())) {
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, outputPath.toFile());
            }
        }
    }
}
