package com.example.travelvideo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Request-scoped observer. Providers publish their final inputs without depending on storage. */
public final class GenerationInputRecorder {
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private static final ObjectMapper JSON = new ObjectMapper();
    private GenerationInputRecorder() {}

    public static Scope open(GenerationArchiveService archive, Long projectId, Long storyboardId,
                             Integer sceneNo, Long jobId, String kind, String provider,
                             Map<String, Object> basis) {
        return new Scope(archive == null ? ignored -> {} : archive::write,
                archive, projectId, storyboardId, sceneNo, jobId, kind, provider, basis);
    }

    public static void submitted(Object input) {
        Scope current = CURRENT.get();
        if (current == null) return;
        current.record.put("input", JSON.convertValue(input, Object.class));
        current.record.put("requestSent", true);
        current.record.put("status", "SUBMITTING");
        current.persist();
    }

    public static void response(Object response) {
        Scope current = CURRENT.get();
        if (current == null) return;
        current.record.put("response", JSON.convertValue(response, Object.class));
        current.persist();
    }

    public static void remoteTask(String id) {
        Scope current = CURRENT.get();
        if (current == null) return;
        current.record.put("remoteTaskId", id);
        current.persist();
    }

    public static final class Scope implements AutoCloseable {
        private final Scope previous;
        private final Consumer<Map<String, Object>> writer;
        private final GenerationArchiveService archive;
        private final Map<String, Object> record = new LinkedHashMap<>();
        private boolean finished;

        private Scope(Consumer<Map<String, Object>> writer, GenerationArchiveService archive,
                      Long projectId, Long storyboardId, Integer sceneNo, Long jobId,
                      String kind, String provider, Map<String, Object> basis) {
            this.writer = writer;
            this.archive = archive;
            previous = CURRENT.get();
            record.put("id", System.currentTimeMillis() + "-" + UUID.randomUUID());
            record.put("schemaVersion", 1);
            record.put("projectId", projectId);
            record.put("storyboardId", storyboardId);
            record.put("sceneNo", sceneNo);
            record.put("jobId", jobId);
            record.put("kind", kind);
            record.put("provider", provider);
            record.put("createdAt", Instant.now().toString());
            record.put("status", "PREPARING");
            record.put("requestSent", false);
            record.put("basis", basis);
            CURRENT.set(this);
            persist();
        }

        public String id() { return String.valueOf(record.get("id")); }

        public void complete(String outputPath) {
            finish("COMPLETED", outputPath);
        }

        public void reused(String outputPath) {
            if (archive != null) {
                try {
                    String source = archive.findSource((Long) record.get("projectId"),
                            String.valueOf(record.get("kind")), outputPath, id());
                    if (source != null) record.put("reusedFrom", source);
                } catch (RuntimeException ignored) { record.put("reuseRecordUnavailable", true); }
            }
            finish("REUSED", outputPath);
        }

        public void failed(Throwable failure) {
            // Provider errors may contain signed URLs or credentials; the task retains its normal error.
            record.put("errorType", failure.getClass().getSimpleName());
            finish("FAILED", null);
        }

        private void finish(String status, String outputPath) {
            record.put("status", status);
            record.put("finishedAt", Instant.now().toString());
            if (outputPath != null) record.put("resultPath", outputPath);
            finished = true;
            persist();
        }

        private void persist() { writer.accept(new LinkedHashMap<>(record)); }

        @Override public void close() {
            try {
                if (!finished) failed(new IllegalStateException("Generation did not finish"));
            } finally {
                if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
            }
        }
    }
}
