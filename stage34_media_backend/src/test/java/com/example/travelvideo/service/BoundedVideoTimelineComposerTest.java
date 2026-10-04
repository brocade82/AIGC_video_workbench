package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BoundedVideoTimelineComposerTest {
    @TempDir Path root;

    @Test
    void transitionFailureCleansTemporaryFilesAndKeepsSourcesAndOldFinal() throws Exception {
        Path first = Files.writeString(root.resolve("first.mp4"), "source-one");
        Path second = Files.writeString(root.resolve("second.mp4"), "source-two");
        Path finalVideo = Files.writeString(root.resolve("final.mp4"), "previous-final");
        var runner = mock(FfmpegProcessRunner.class); var executions = new AtomicInteger();
        when(runner.run(anyList(), any(), anyString())).thenAnswer(invocation -> {
            List<String> command = invocation.getArgument(0);
            // 模拟一个主体成功后，转场生成部分文件并失败。
            Files.writeString(Path.of(command.get(command.size() - 1)), "partial-render");
            if (executions.incrementAndGet() == 2) throw new IOException("模拟转场失败");
            return "";
        });
        var scene = new Storyboard(); scene.setTransition("叠化");
        var composer = new BoundedVideoTimelineComposer(runner, new VideoTransitionPlanner());
        assertThrows(IOException.class, () -> composer.compose(List.of(scene, new Storyboard()),
                List.of(first.toString(), second.toString()), List.of(3, 3), finalVideo.toString(),
                "ffmpeg.exe", null, message -> {}));
        assertEquals("source-one", Files.readString(first)); assertEquals("source-two", Files.readString(second));
        assertEquals("previous-final", Files.readString(finalVideo));
        try (var files = Files.list(root)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith(".timeline-")));
        }
    }

    @Test
    void missingClipFailsBeforeStartingProcessesOrCreatingTemporaryFiles() throws Exception {
        var runner = mock(FfmpegProcessRunner.class);
        var composer = new BoundedVideoTimelineComposer(runner, new VideoTransitionPlanner());
        assertThrows(IOException.class, () -> composer.compose(List.of(new Storyboard()),
                List.of(root.resolve("missing.mp4").toString()), List.of(3),
                root.resolve("final.mp4").toString(), "ffmpeg.exe", null, message -> {}));
        verifyNoInteractions(runner);
        try (var files = Files.list(root)) { assertEquals(0, files.count()); }
    }
}
