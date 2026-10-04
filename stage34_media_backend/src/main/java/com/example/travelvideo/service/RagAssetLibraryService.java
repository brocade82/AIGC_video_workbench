package com.example.travelvideo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 浙江文旅 RAG 图片素材库索引，供分镜预览与素材替换使用。
 */
@Service
@Slf4j
public class RagAssetLibraryService {

    private final Path assetRoot;
    public Path getAssetRoot() { return assetRoot; }

    public RagAssetLibraryService(@Value("${workbench.rag-assets-dir:../stage2_text_engine/zj_wenlv_rag/assets/img}") String dir) {
        this.assetRoot = Paths.get(dir).toAbsolutePath().normalize();
    }

    public List<Map<String, Object>> list(String category, String scenic, String query, int limit) {
        List<Map<String, Object>> result = scan(category, scenic, query);
        int max = Math.max(1, Math.min(limit <= 0 ? 200 : limit, 500));
        return result.size() > max ? result.subList(0, max) : result;
    }

    /** 素材库统计和分页需要完整列表，不能使用分镜选择接口的 500 条上限。 */
    public List<Map<String, Object>> listAll() {
        return scan(null, null, null);
    }

    private List<Map<String, Object>> scan(String category, String scenic, String query) {
        List<Map<String, Object>> result = new ArrayList<>();
        Map<String, Map<String, Object>> metadata = readImageMetadata();
        if (!Files.isDirectory(assetRoot)) {
            return result;
        }
        String scenicFilter = normalizeScenic(scenic);
        try (Stream<Path> stream = Files.walk(assetRoot)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> isImage(p))
                    .forEach(p -> {
                        Path rel = assetRoot.relativize(p);
                        String[] parts = new String[0];
                        String relText = rel.toString().replace('\\', '/');
                        if (relText.contains("/")) {
                            parts = relText.split("/");
                        }
                        String cat = parts.length > 0 ? parts[0] : "scenic";
                        String name = parts.length > 1 ? parts[1] : "";
                        String fileName = p.getFileName().toString();
                        if (category != null && !category.isBlank() && !cat.equalsIgnoreCase(category)) {
                            return;
                        }
                        if (scenicFilter != null && !scenicFilter.isBlank() && !name.contains(scenicFilter)) {
                            return;
                        }
                        if (query != null && !query.isBlank()
                                && !(fileName.contains(query) || name.contains(query))) {
                            return;
                        }
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("url", "/rag-assets/" + relText);
                        item.put("relativePath", relText);
                        item.put("category", cat);
                        item.put("scenic", name);
                        item.put("fileName", fileName);
                        Map<String, Object> source = metadata.getOrDefault(relText, Map.of());
                        item.put("description", source.isEmpty() ? cat + " " + name + " " + fileName
                                : source.getOrDefault("query", "") + " " + source.getOrDefault("alt", ""));
                        item.put("sourceUrl", source.getOrDefault("url", ""));
                        result.add(item);
                    });
        } catch (IOException e) {
            log.warn("扫描 RAG 素材失败: {}", e.getMessage());
        }
        return result;
    }

    private Map<String, Map<String, Object>> readImageMetadata() {
        Map<String, Map<String, Object>> result = new HashMap<>();
        Path file = assetRoot.resolveSibling("pexels_meta.jsonl");
        if (!Files.isRegularFile(file)) return result;
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try (var lines = Files.lines(file)) {
            lines.filter(line -> !line.isBlank()).forEach(line -> {
                try {
                    Map<String, Object> record = mapper.readValue(line,
                            new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                    String path = String.valueOf(record.getOrDefault("local_path", "")).replace('\\', '/');
                    if (path.startsWith("img/")) path = path.substring(4);
                    if (!path.isBlank()) result.put(path, record);
                } catch (Exception ignored) { /* 单条无效元数据不影响素材列表。 */ }
            });
        } catch (IOException e) { log.warn("图片描述元数据读取失败: {}", e.getMessage()); }
        return result;
    }

    public String sampleUrl(String scenic) {
        if (scenic == null || scenic.isBlank()) {
            return null;
        }
        List<Map<String, Object>> list = list("scenic", scenic, "", 12);
        if (!list.isEmpty()) {
            return String.valueOf(list.get(0).get("url"));
        }
        list = list("", scenic, "", 8);
        return list.isEmpty() ? null : String.valueOf(list.get(0).get("url"));
    }

    public String copyToProject(String relativePath, Long projectId, String sceneFileName) throws IOException {
        Path source = assetRoot.resolve(relativePath).normalize();
        if (!source.startsWith(assetRoot) || !Files.isRegularFile(source)) {
            throw new IOException("素材不存在: " + relativePath);
        }
        Path targetDir = Paths.get("data", "projects", "p" + projectId).toAbsolutePath().normalize();
        Files.createDirectories(targetDir);
        String extension = extensionOf(source.getFileName().toString());
        Path target = targetDir.resolve(sceneFileName + extension);
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        return target.toString();
    }

    public Path resolveAsset(String relativePath) throws IOException {
        Path source = assetRoot.resolve(relativePath).normalize();
        if (!source.startsWith(assetRoot) || !Files.isRegularFile(source)) {
            throw new IOException("素材不存在: " + relativePath);
        }
        return source;
    }

    public Map<String, Object> toPublicUrl(String filePath) {
        Map<String, Object> result = new HashMap<>();
        result.put("filePath", filePath);
        if (filePath == null) {
            result.put("url", "");
            return result;
        }
        Path path = Paths.get(filePath);
        Path data = Paths.get("data").toAbsolutePath().normalize();
        try {
            if (path.toAbsolutePath().normalize().startsWith(data)) {
                Path rel = data.relativize(path.toAbsolutePath().normalize());
                result.put("url", "/data/" + rel.toString().replace('\\', '/'));
            } else if (path.toAbsolutePath().normalize().startsWith(assetRoot)) {
                Path rel = assetRoot.relativize(path.toAbsolutePath().normalize());
                result.put("url", "/rag-assets/" + rel.toString().replace('\\', '/'));
            } else {
                result.put("url", "");
            }
        } catch (Exception e) {
            result.put("url", "");
        }
        return result;
    }

    private boolean isImage(Path p) {
        String name = p.getFileName().toString().toLowerCase();
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".webp") || name.endsWith(".bmp");
    }

    private String extensionOf(String name) {
        int idx = name.lastIndexOf('.');
        if (idx < 0) {
            return ".png";
        }
        String ext = name.substring(idx).toLowerCase();
        return ext.matches("\\.(png|jpg|jpeg|webp|bmp)") ? ext : ".png";
    }

    private String normalizeScenic(String scenic) {
        if (scenic == null) {
            return null;
        }
        if (scenic.equals("西溪湿地")) {
            return "西溪国家湿地公园";
        }
        return scenic;
    }
}
