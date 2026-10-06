package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.CyclicBarrier;
import static org.junit.jupiter.api.Assertions.*;

class GenerationArchiveServiceTest {
    @TempDir Path root;

    @Test void preservesActualSnapshotUnknownResponseFieldsAndReuseAcrossServiceRestart() {
        var archive = new GenerationArchiveService(root.toString());
        String id;
        try (var trace = GenerationInputRecorder.open(archive, 8L, 21L, 2, 51L, "VIDEO", "comfyui-cloud-new",
                Map.of("generationPrompt", "editable prompt before submission"))) {
            id = trace.id();
            GenerationInputRecorder.submitted(Map.of("prompt", "final prompt with constraints",
                    "workflow", Map.of("seed", 1234, "API_KEY", "must-not-appear")));
            GenerationInputRecorder.remoteTask("cloud-123");
            GenerationInputRecorder.response(Map.of("continuity", Map.of("subject", "same subject"),
                    "search_query", "杭州黄昏", "rag_source_ids", java.util.List.of("rag-001")));
            trace.complete("scene_2.mp4");
        }
        var restarted = new GenerationArchiveService(root.toString());
        var record = restarted.read(8L, id);
        assertEquals("COMPLETED", record.get("status"));
        assertEquals("cloud-123", record.get("remoteTaskId"));
        assertTrue(String.valueOf(record.get("input")).contains("final prompt with constraints"));
        assertFalse(record.toString().contains("must-not-appear"));
        assertTrue(String.valueOf(record.get("response")).contains("rag_source_ids"));
        assertFalse(restarted.list(8L, 21L, "VIDEO", false).get(0).containsKey("input"));
        assertTrue(restarted.list(8L, 99L, null, false).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> restarted.read(9L, id));
        assertThrows(IllegalArgumentException.class, () -> restarted.read(8L, "../outside"));
        String reuseId;
        try (var reuse = GenerationInputRecorder.open(restarted, 8L, 21L, 2, 52L, "VIDEO", "comfyui-cloud-new", Map.of())) {
            reuseId = reuse.id(); reuse.reused("scene_2.mp4");
        }
        var reused = restarted.read(8L, reuseId);
        assertEquals("REUSED", reused.get("status")); assertEquals(id, reused.get("reusedFrom"));
        assertEquals(false, reused.get("requestSent")); assertFalse(reused.containsKey("input"));
    }

    @Test void interruptedAttemptIsFailedAndDoesNotLeakIntoNextRequest() {
        var archive = new GenerationArchiveService(root.toString());
        String failed;
        try (var trace = GenerationInputRecorder.open(archive, 1L, 10L, 1, 1L, "VOICE", "edge", Map.of())) {
            failed = trace.id(); GenerationInputRecorder.submitted(Map.of("text", "first attempt"));
        }
        assertEquals("FAILED", archive.read(1L, failed).get("status"));
        GenerationInputRecorder.submitted(Map.of("text", "outside any task"));
        try (var trace = GenerationInputRecorder.open(archive, 1L, 11L, 2, 2L, "VOICE", "edge", Map.of())) {
            trace.reused("old.mp3");
        }
        assertEquals(2, archive.list(1L, null, "VOICE", true).size());
        assertTrue(archive.list(1L, 11L, "VOICE", true).stream().noneMatch(r -> r.containsKey("input")));
    }

    @Test void concurrentProjectsKeepTheirOwnProviderInputs() throws Exception {
        var archive = new GenerationArchiveService(root.toString());
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> concurrent(archive, barrier, 1L, "first"));
            var second = pool.submit(() -> concurrent(archive, barrier, 2L, "second"));
            first.get(); second.get();
            assertTrue(archive.list(1L, null, "MUSIC", true).get(0).toString().contains("first"));
            assertFalse(archive.list(1L, null, "MUSIC", true).get(0).toString().contains("second"));
            assertTrue(archive.list(2L, null, "MUSIC", true).get(0).toString().contains("second"));
        } finally { pool.shutdownNow(); }
    }

    private void concurrent(GenerationArchiveService archive, CyclicBarrier barrier, Long projectId, String text) {
        try (var trace = GenerationInputRecorder.open(archive, projectId, null, null, 1L, "MUSIC", "funmusic", Map.of())) {
            try { barrier.await(); } catch (Exception e) { throw new RuntimeException(e); }
            GenerationInputRecorder.submitted(Map.of("input", Map.of("prompt", text)));
            trace.complete(text + ".wav");
        }
    }
}
