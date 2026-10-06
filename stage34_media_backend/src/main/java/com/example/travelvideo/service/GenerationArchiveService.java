package com.example.travelvideo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Small JSON archive under each project's existing media directory; no generation API calls. */
@Service
@Slf4j
public class GenerationArchiveService {
    private static final Set<String> SECRET_KEYS = Set.of("authorization", "apikey", "apisecret",
            "password", "secret", "accesstoken", "refreshtoken", "signedurl", "token");
    private final Path root;
    private final ObjectMapper json = new ObjectMapper();

    public GenerationArchiveService(@Value("${file.storage.base-dir:./data}") String baseDir) {
        root = Path.of(baseDir).toAbsolutePath().normalize().resolve("projects");
    }

    private Path directory(Long projectId) {
        if (projectId == null) throw new IllegalArgumentException("项目编号不能为空");
        Path path = root.resolve("p" + projectId).resolve("generation_records").normalize();
        if (!path.startsWith(root)) throw new IllegalArgumentException("无效项目路径");
        return path;
    }

    private Path file(Long projectId, String id) {
        if (id == null || !id.matches("[A-Za-z0-9-]{1,90}")) {
            throw new IllegalArgumentException("无效生成记录编号");
        }
        return directory(projectId).resolve(id + ".json");
    }

    public void write(Map<String, Object> record) {
        Path temp = null;
        try {
            Long projectId = ((Number) record.get("projectId")).longValue();
            Path target = file(projectId, String.valueOf(record.get("id")));
            Files.createDirectories(target.getParent());
            temp = Files.createTempFile(target.getParent(), ".record-", ".tmp");
            json.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), sanitize(record));
            try { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            // An observer storage failure must not turn a usable video into a failed generation task.
            log.warn("无法保存生成输入记录 {} ({})", record.get("id"), e.getClass().getSimpleName());
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
        }
    }

    public Map<String, Object> read(Long projectId, String id) {
        Path path = file(projectId, id);
        if (!Files.isRegularFile(path)) throw new IllegalArgumentException("生成记录不存在");
        try {
            Map<String, Object> record = json.readValue(path.toFile(), new TypeReference<>() {});
            if (((Number) record.get("projectId")).longValue() != projectId.longValue()) {
                throw new IllegalArgumentException("生成记录不属于当前项目");
            }
            return record;
        } catch (IOException e) { throw new IllegalArgumentException("生成记录无法读取", e); }
    }

    public List<Map<String, Object>> list(Long projectId, Long storyboardId, String kind, boolean full) {
        Path directory = directory(projectId);
        if (!Files.isDirectory(directory)) return List.of();
        List<Map<String, Object>> records = new ArrayList<>();
        try (var files = Files.list(directory)) {
            for (Path path : files.filter(p -> p.getFileName().toString().matches("[A-Za-z0-9-]+\\.json"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList()) {
                try {
                    String name = path.getFileName().toString();
                    Map<String, Object> record = read(projectId, name.substring(0, name.length() - 5));
                    if (storyboardId != null && (!(record.get("storyboardId") instanceof Number n)
                            || n.longValue() != storyboardId.longValue())) continue;
                    if (kind != null && !kind.isBlank() && !kind.equals(record.get("kind"))) continue;
                    if (!full) {
                        record = new LinkedHashMap<>(record);
                        record.remove("input"); record.remove("response"); record.remove("basis");
                    }
                    records.add(record);
                } catch (RuntimeException e) { log.warn("跳过不可读生成记录 {}", path.getFileName()); }
            }
        } catch (IOException e) { throw new IllegalArgumentException("生成记录目录无法读取", e); }
        return records;
    }

    String findSource(Long projectId, String kind, String resultPath, String excludingId) {
        if (resultPath == null) return null;
        for (var record : list(projectId, null, kind, false)) {
            if (excludingId.equals(record.get("id")) || !resultPath.equals(record.get("resultPath"))) continue;
            if ("COMPLETED".equals(record.get("status"))) return String.valueOf(record.get("id"));
            if (record.get("reusedFrom") instanceof String source) return source;
        }
        return null;
    }

    private Object sanitize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                String normalized = String.valueOf(key).replaceAll("[_-]", "").toLowerCase(Locale.ROOT);
                if (!SECRET_KEYS.contains(normalized)) result.put(String.valueOf(key), sanitize(item));
            });
            return result;
        }
        if (value instanceof List<?> list) return list.stream().map(this::sanitize).toList();
        return value;
    }
}
