package com.example.travelvideo.service;

import com.example.travelvideo.config.AssetVectorProperties;
import com.example.travelvideo.util.ImageModuleHttpClient;
import com.example.travelvideo.repository.AssetRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/** 图片描述/生成提示词向量索引。真实与 AI 图片分别落盘，绝不读写阶段二的索引文件。 */
@Service
public class AssetVectorService {
    public record Entry(String assetKey, String origin, String model, String textHash, double[] vector, String indexedAt) {}
    private final AssetVectorProperties config;
    private final AssetCatalogService catalog;
    private final AssetRepository assets;
    private final Path root;
    private final ObjectMapper json = new ObjectMapper();
    public AssetVectorService(AssetVectorProperties config, AssetCatalogService catalog, AssetRepository assets,
                              @Value("${file.storage.base-dir:./data}") String dataDir) {
        this.config = config; this.catalog = catalog; this.assets = assets;
        root = Path.of(dataDir).toAbsolutePath().normalize().resolve("asset-vectors");
    }
    public boolean isConfigured() { return config.isConfigured(); }
    @Async public void indexAssetAsync(Long id) {
        var asset = assets.findById(id).orElse(null);
        if (asset == null || !"image".equals(asset.getType())) return;
        String origin = AssetProvenance.origin(asset);
        if (!Set.of("REAL", "AI").contains(origin)) return;
        Map<String, Object> item = new HashMap<>(); item.put("id", String.valueOf(id));
        item.put("name", asset.getName()); item.put("source", asset.getSource()); item.put("available", true);
        AssetCatalogService.addProvenance(item, asset);
        try { index(item); } catch (Exception ignored) { /* 状态和错误已登记，图片继续保留。 */ }
    }
    public void index(Map<String, Object> item) throws Exception {
        String key = String.valueOf(item.get("id")), origin = String.valueOf(item.get("imageOrigin"));
        try {
            requireConfigured();
            if (!Boolean.TRUE.equals(item.get("available"))) throw new IllegalArgumentException("图片文件不存在");
            if (!Set.of("REAL", "AI").contains(origin)) throw new IllegalArgumentException("来源待确认图片暂不进入实拍或 AI 索引");
            String text = text(item), hash = hash(text);
            Path path = entryPath(key, origin);
            synchronized (this) {
                if (Files.isRegularFile(path)) {
                    Entry saved = json.readValue(path.toFile(), Entry.class);
                    if (saved.model().equals(config.getModel()) && saved.textHash().equals(hash)) {
                        status(key, "INDEXED", null); return;
                    }
                }
            }
            Entry entry = new Entry(key, origin, config.getModel(), hash, embed(text), LocalDateTime.now().toString());
            synchronized (this) {
                Files.createDirectories(path.getParent());
                Path temp = path.resolveSibling(path.getFileName() + "." + UUID.randomUUID() + ".tmp");
                try {
                    json.writeValue(temp.toFile(), entry);
                    Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(temp); }
            }
            status(key, "INDEXED", null);
        } catch (Exception error) {
            status(key, isConfigured() ? "FAILED" : "PENDING", error.getMessage()); throw error;
        }
    }
    public List<Map<String, Object>> search(String query, String origin, int limit) throws Exception {
        requireConfigured();
        if (query == null || query.isBlank() || query.length() > 2000) throw new IllegalArgumentException("检索描述应为 1 至 2000 字");
        List<String> partitions = partitions(origin);
        double[] vector = embed(query);
        Map<String, Map<String, Object>> current = new HashMap<>();
        for (var item : catalog.allImages(null)) current.put(String.valueOf(item.get("id")), item);
        List<Map<String, Object>> found = new ArrayList<>();
        for (String partition : partitions) {
            Path dir = root.resolve(partition.toLowerCase(Locale.ROOT));
            if (!Files.isDirectory(dir)) continue;
            try (var files = Files.list(dir)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".json")).toList()) {
                    Entry entry;
                    try { entry = json.readValue(file.toFile(), Entry.class); } catch (Exception ignored) { continue; }
                    var item = current.get(entry.assetKey());
                    if (item == null || !Boolean.TRUE.equals(item.get("available")) || !partition.equals(item.get("imageOrigin"))
                            || !entry.model().equals(config.getModel()) || entry.vector().length != vector.length
                            || !entry.textHash().equals(hash(text(item)))) continue;
                    double score = 0; for (int i = 0; i < vector.length; i++) score += vector[i] * entry.vector()[i];
                    var match = new LinkedHashMap<>(item); match.put("score", score); match.put("indexStatus", "INDEXED");
                    found.add(match);
                }
            }
        }
        found.sort(Comparator.comparingDouble((Map<String, Object> item) -> ((Number) item.get("score")).doubleValue())
                .reversed().thenComparing(item -> String.valueOf(item.get("id"))));
        return found.stream().limit(Math.max(1, Math.min(limit, 100))).toList();
    }
    public synchronized void remove(String key) throws Exception {
        for (String origin : List.of("REAL", "AI")) Files.deleteIfExists(entryPath(key, origin));
    }
    public boolean indexed(Map<String, Object> item) {
        String origin = String.valueOf(item.get("imageOrigin"));
        if (!Set.of("REAL", "AI").contains(origin)) return false;
        try {
            Path path = entryPath(String.valueOf(item.get("id")), origin);
            if (!Files.isRegularFile(path)) return false;
            Entry entry = json.readValue(path.toFile(), Entry.class);
            return entry.model().equals(config.getModel()) && entry.textHash().equals(hash(text(item)));
        } catch (Exception ignored) { return false; }
    }
    public static List<String> partitions(String origin) {
        if (origin == null || origin.isBlank() || "ALL".equalsIgnoreCase(origin)) return List.of("REAL", "AI");
        String value = AssetProvenance.normalize(origin);
        if ("UNKNOWN".equals(value)) throw new IllegalArgumentException("向量检索范围只支持 REAL、AI、ALL");
        return List.of(value);
    }
    private Path entryPath(String key, String origin) throws Exception {
        return root.resolve(origin.toLowerCase(Locale.ROOT)).resolve(hash(key) + ".json");
    }
    private String text(Map<String, Object> item) {
        String result = Objects.toString(item.get("description"), "");
        if (result.isBlank()) result = Objects.toString(item.get("name"), "") + " " + Objects.toString(item.get("source"), "");
        return result.length() > 8000 ? result.substring(0, 8000) : result;
    }
    private String hash(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }
    private void status(String key, String status, String error) {
        if (!key.matches("\\d+")) return;
        assets.findById(Long.valueOf(key)).ifPresent(asset -> {
            asset.setIndexStatus(status); asset.setIndexError(error); assets.save(asset);
        });
    }
    private void requireConfigured() {
        if (!isConfigured()) throw new IllegalArgumentException("图片描述向量化服务尚未配置");
    }
    private double[] embed(String text) throws Exception {
        var body = json.createObjectNode(); body.put("model", config.getModel()); body.put("input", text);
        var response = ImageModuleHttpClient.exchange("POST", config.getEndpoint(), json.writeValueAsString(body),
                config.getApiKey(), config.getTimeoutMs(), 2 * 1024 * 1024);
        if (response.status() / 100 != 2) throw new java.io.IOException("向量化失败，HTTP " + response.status());
        var embedding = json.readTree(response.body()).path("data").path(0).path("embedding");
        if (!embedding.isArray() || embedding.isEmpty() || embedding.size() > 16384)
            throw new java.io.IOException("向量接口未返回有效 embedding");
        double[] vector = new double[embedding.size()]; double norm = 0;
        for (int i = 0; i < vector.length; i++) {
            if (!embedding.get(i).isNumber()) throw new java.io.IOException("向量元素必须为数字");
            vector[i] = embedding.get(i).asDouble();
            if (!Double.isFinite(vector[i])) throw new java.io.IOException("向量包含非有限数值");
            norm += vector[i] * vector[i];
        }
        if (!(norm > 0) || !Double.isFinite(norm)) throw new java.io.IOException("向量不能为零或非有限值");
        norm = Math.sqrt(norm); for (int i = 0; i < vector.length; i++) vector[i] /= norm;
        return vector;
    }
}
