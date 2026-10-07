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

    @Test void automaticMusicFollowsEveryShotAndChangesBeyondFirstShotInvalidateCache() throws Exception {
        RecordingProvider provider = new RecordingProvider();
        Project project = new Project(); project.setId(23L); project.setDuration("30s");
        project.setCity("湖州"); project.setScenicSpot("南浔古镇"); project.setVideoStyle("唯美抒情");
        project.setMusicProvider(provider.id());
        Storyboard first = musicShot(1, 4, "轻柔古筝", "宁静");
        Storyboard second = musicShot(2, 12, "弦乐渐强", "期待");
        Storyboard third = musicShot(3, 14, "钢琴余音", "温暖");
        var scenes = List.of(third, first, second);
        var repository = mock(StoryboardRepository.class);
        when(repository.findByProjectIdOrderBySceneNo(23L)).thenReturn(scenes);
        var service = musicService(provider, repository);
        service.prepare(project, scenes, temp);
        assertTrue(provider.lastPrompt.contains("南浔古镇"));
        assertTrue(provider.lastPrompt.contains("1（0–4秒）：轻柔古筝，情绪：宁静"));
        assertTrue(provider.lastPrompt.contains("2（4–16秒）：弦乐渐强，情绪：期待"));
        assertTrue(provider.lastPrompt.contains("3（16–30秒）：钢琴余音，情绪：温暖"));
        assertTrue(provider.lastPrompt.contains("纯器乐，无人声"));
        service.prepare(project, scenes, temp); assertEquals(1, provider.calls);
        second.setBgmStyle("节奏鼓点");
        assertThrows(IllegalArgumentException.class, () -> service.requireExisting(project));
        service.prepare(project, scenes, temp); assertEquals(2, provider.calls);
        assertTrue(provider.lastPrompt.contains("节奏鼓点"));
        third.setEmotion("怀旧");
        assertThrows(IllegalArgumentException.class, () -> service.requireExisting(project));
        service.prepare(project, scenes, temp); assertEquals(3, provider.calls);
        second.setDuration(10);
        assertThrows(IllegalArgumentException.class, () -> service.requireExisting(project));
        service.prepare(project, scenes, temp); assertEquals(4, provider.calls);
        assertTrue(provider.lastPrompt.contains("3（14–28秒）"));
    }

    @Test void explicitMusicDescriptionRemainsAuthoritativeAndDoesNotRegenerateForShotEdits() throws Exception {
        RecordingProvider provider = new RecordingProvider();
        Project project = new Project(); project.setDuration("30s"); project.setMusicProvider(provider.id());
        project.setMusicPrompt("慢速钢琴，全片平静");
        Storyboard shot = musicShot(1, 30, "摇滚", "激昂");
        var service = musicService(provider, mock(StoryboardRepository.class));
        service.prepare(project, List.of(shot), temp);
        assertEquals("慢速钢琴，全片平静。纯器乐，无人声，适合作为旁白背景。", provider.lastPrompt);
        shot.setEmotion("怀旧"); shot.setBgmStyle("鼓点"); shot.setDuration(29);
        service.prepare(project, List.of(shot), temp); assertEquals(1, provider.calls);
        assertEquals("慢速钢琴，全片平静", project.getMusicPrompt());
    }

    @Test void longAutomaticDescriptionsStayBoundedAndRetainAllShotTimeRanges() throws Exception {
        RecordingProvider provider = new RecordingProvider();
        Project project = new Project(); project.setDuration("30s"); project.setMusicProvider(provider.id());
        List<Storyboard> scenes = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) scenes.add(musicShot(i + 1, 2, "钢琴🎵弦乐".repeat(30), "轻柔温暖".repeat(10)));
        musicService(provider, mock(StoryboardRepository.class)).prepare(project, scenes, temp);
        assertTrue(provider.lastPrompt.length() < 2000);
        for (int i = 0; i < 20; i++) assertTrue(provider.lastPrompt.contains((i + 1) + "（" + i * 2 + "–" + (i + 1) * 2 + "秒）"));
    }

    @Test void historicalTrackCanStillBeComposedAndExplicitUpdateUsesFullFilmDescription() throws Exception {
        RecordingProvider provider = new RecordingProvider();
        Project project = new Project(); project.setId(24L); project.setDuration("30s"); project.setMusicProvider(provider.id());
        var scenes = List.of(musicShot(1, 15, "古筝", "宁静"), musicShot(2, 15, "钢琴", "温暖"));
        String oldPrompt = "古筝。纯器乐，无人声，适合作为旁白背景。";
        Path oldTrack = temp.resolve("old.wav"); provider.generate(oldPrompt, 30, oldTrack);
        project.setMusicPath(oldTrack.toString());
        project.setMusicFingerprint(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest((provider.id() + "\n" + oldPrompt + "\n30").getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        var repository = mock(StoryboardRepository.class);
        when(repository.findByProjectIdOrderBySceneNo(24L)).thenReturn(scenes);
        var service = musicService(provider, repository);
        service.requireExisting(project); assertEquals(1, provider.calls);
        service.prepare(project, scenes, temp); assertEquals(2, provider.calls);
        assertTrue(provider.lastPrompt.contains("钢琴")); assertTrue(Files.exists(oldTrack));
    }

    private WorkbenchMusicService musicService(RecordingProvider provider, StoryboardRepository repository) {
        return new WorkbenchMusicService(new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of(provider)),
                mock(ProjectRepository.class), repository, new FileValidationService());
    }

    private Storyboard musicShot(int scene, int duration, String style, String emotion) {
        Storyboard shot = new Storyboard(); shot.setSceneNo(scene); shot.setDuration(duration);
        shot.setBgmStyle(style); shot.setEmotion(emotion); return shot;
    }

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
        String lastPrompt;

        @Override public String id() { return providerId; }
        @Override public String label() { return "测试音乐"; }
        @Override public boolean isConfigured() { return configured; }

        @Override
        public void generate(String prompt, int durationSeconds, Path outputPath) throws Exception {
            calls++;
            lastPrompt = prompt;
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
