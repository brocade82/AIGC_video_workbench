package com.example.travelvideo.service;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.entity.AssetUsage;
import com.example.travelvideo.repository.AssetRepository;
import com.example.travelvideo.repository.AssetUsageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** 把已上传素材和本地 RAG 图片组成同一份可分页的素材目录。 */
@Service
public class AssetCatalogService {
    private final AssetRepository assetRepository;
    private final AssetUsageRepository usageRepository;
    private final RagAssetLibraryService ragAssets;

    public AssetCatalogService(AssetRepository assetRepository, AssetUsageRepository usageRepository,
                               RagAssetLibraryService ragAssets) {
        this.assetRepository = assetRepository;
        this.usageRepository = usageRepository;
        this.ragAssets = ragAssets;
    }

    public Map<String, Object> catalog(int page, int size, String type, String license, boolean recent) {
        return catalog(page, size, type, license, recent, null);
    }

    public Map<String, Object> catalog(int page, int size, String type, String license, boolean recent, String origin) {
        return catalog(page, size, type, license, recent, origin, null);
    }

    public Map<String, Object> catalog(int page, int size, String type, String license, boolean recent, String origin, String query) {
        if (query != null && query.length() > 200) throw new IllegalArgumentException("搜索关键词不能超过 200 个字符");
        String normalizedQuery = normalizeSearchText(query);
        List<String> keywords = normalizedQuery.isBlank() ? List.of() : List.of(normalizedQuery.split("(?U)\\s+"));
        String originFilter = origin == null || origin.isBlank() ? null : AssetProvenance.normalize(origin);
        List<Map<String, Object>> all = entries();

        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("image", all.stream().filter(item -> "image".equals(item.get("type"))).count());
        counts.put("realImage", all.stream().filter(item -> "image".equals(item.get("type")) && "REAL".equals(item.get("imageOrigin"))).count());
        counts.put("aiImage", all.stream().filter(item -> "image".equals(item.get("type")) && "AI".equals(item.get("imageOrigin"))).count());
        counts.put("unknownImage", all.stream().filter(item -> "image".equals(item.get("type")) && "UNKNOWN".equals(item.get("imageOrigin"))).count());
        counts.put("audio", all.stream().filter(item -> "audio".equals(item.get("type"))).count());
        counts.put("video", all.stream().filter(item -> "video".equals(item.get("type"))).count());
        counts.put("authorized", all.stream().filter(item -> "AUTHORIZED".equals(item.get("licenseStatus"))).count());
        counts.put("reviewed", all.stream().filter(item -> Boolean.TRUE.equals(item.get("reviewed"))).count());
        counts.put("legacy", all.stream().filter(item -> "AUTHORIZED".equals(item.get("licenseStatus"))
                && !Boolean.TRUE.equals(item.get("reviewed"))).count());
        counts.put("pending", all.stream().filter(item -> "PENDING".equals(item.get("licenseStatus"))).count());
        counts.put("blocked", all.stream().filter(item -> "BLOCKED".equals(item.get("licenseStatus"))).count());

        List<Map<String, Object>> filtered = all.stream()
                .filter(item -> originFilter == null || ("image".equals(item.get("type")) && originFilter.equals(item.get("imageOrigin"))))
                .filter(item -> type == null || type.isBlank() || type.equals(item.get("type")))
                .filter(item -> license == null || license.isBlank()
                        || ("REVIEWED".equalsIgnoreCase(license) && Boolean.TRUE.equals(item.get("reviewed")))
                        || ("UNREVIEWED".equalsIgnoreCase(license) && !Boolean.TRUE.equals(item.get("reviewed"))
                        && !"BLOCKED".equals(item.get("licenseStatus")))
                        || ("LEGACY".equalsIgnoreCase(license) && "AUTHORIZED".equals(item.get("licenseStatus"))
                        && !Boolean.TRUE.equals(item.get("reviewed")))
                        || license.equalsIgnoreCase(String.valueOf(item.get("licenseStatus"))))
                .filter(item -> !recent || item.get("recentAt") != null)
                .filter(item -> matchesKeywords(item, keywords))
                .sorted(Comparator.comparing((Map<String, Object> item) -> (LocalDateTime) item.get("recentAt"),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(item -> String.valueOf(item.get("id"))))
                .toList();
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        long requestedStart = (long) safePage * safeSize;
        int start = (int) Math.min(requestedStart, filtered.size());
        int end = Math.min(start + safeSize, filtered.size());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("items", filtered.subList(start, end));
        response.put("total", filtered.size());
        response.put("counts", counts);
        response.put("page", safePage);
        response.put("size", safeSize);
        return response;
    }

    private boolean matchesKeywords(Map<String, Object> item, List<String> keywords) {
        if (keywords.isEmpty()) return true;
        // AI 图片的 description 已保存原始生成提示词；分区和授权信息不参与文本匹配。
        String text = normalizeSearchText(String.join("\n",
                Objects.toString(item.get("name"), ""), Objects.toString(item.get("description"), ""),
                Objects.toString(item.get("source"), ""), Objects.toString(item.get("sourceUrl"), "")));
        return keywords.stream().allMatch(text::contains);
    }

    private static String normalizeSearchText(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    private List<Map<String, Object>> entries() {
        Map<String, AssetUsage> usage = new HashMap<>();
        usageRepository.findAll().forEach(item -> usage.put(item.getAssetKey(), item));
        List<Map<String, Object>> all = new ArrayList<>();

        for (Asset asset : assetRepository.findAll()) {
            String key = "upload:" + asset.getId();
            AssetUsage used = usage.get(key);
            LocalDateTime lastUsedAt = used == null ? null : used.getLastUsedAt();
            LocalDateTime recentAt = latest(asset.getUploadedAt(), lastUsedAt);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(asset.getId()));
            item.put("sourceType", asset.getSourceType() == null ? "upload" : asset.getSourceType());
            addProvenance(item, asset);
            item.put("name", asset.getName());
            item.put("type", asset.getType());
            item.put("sizeBytes", asset.getSizeBytes());
            item.put("licenseStatus", asset.getLicenseStatus());
            item.put("source", asset.getSource());
            item.put("owner", asset.getOwner());
            item.put("scope", asset.getScope());
            item.put("proof", asset.getProof());
            item.put("reviewed", hasReviewedProof(asset));
            item.put("uploadedAt", asset.getUploadedAt());
            item.put("lastUsedAt", lastUsedAt);
            item.put("recentAt", recentAt);
            item.put("recentReason", lastUsedAt != null && Objects.equals(recentAt, lastUsedAt) ? "used"
                    : "generated".equals(asset.getSourceType()) ? "generated" : "uploaded");
            item.put("url", AssetProvenance.url(asset.getFilePath()));
            item.put("available", asset.getFilePath() != null && Files.isRegularFile(Path.of(asset.getFilePath())));
            all.add(item);
        }

        for (Map<String, Object> image : ragAssets.listAll()) {
            String relative = String.valueOf(image.get("relativePath"));
            AssetUsage used = usage.get("rag:" + relative);
            LocalDateTime lastUsedAt = used == null ? null : used.getLastUsedAt();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", "rag:" + relative);
            item.put("sourceType", "rag");
            item.put("imageOrigin", "REAL");
            item.put("description", image.getOrDefault("description", image.get("fileName")));
            item.put("sourceUrl", image.get("sourceUrl"));
            item.put("indexStatus", "PENDING");
            item.put("name", image.get("fileName"));
            item.put("type", "image");
            item.put("sizeBytes", null);
            item.put("licenseStatus", "PENDING");
            item.put("source", "本地 RAG 素材库");
            item.put("owner", "来源待核验");
            item.put("scope", "未登记授权信息");
            item.put("proof", "");
            item.put("reviewed", false);
            item.put("uploadedAt", null);
            item.put("lastUsedAt", lastUsedAt);
            item.put("recentAt", lastUsedAt);
            item.put("recentReason", "used");
            item.put("url", image.get("url"));
            item.put("available", true);
            all.add(item);
        }

        return all;
    }

    public List<Asset> requireAuthorizedImages(List<Long> assetIds) {
        if (assetIds == null || assetIds.isEmpty()) return List.of();
        List<Asset> result = new ArrayList<>();
        for (Long id : assetIds.stream().distinct().toList()) {
            if (id == null) throw new IllegalArgumentException("素材 ID 不能为空");
            Asset asset = assetRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("素材不存在: " + id));
            if (!"image".equals(asset.getType()) || !"AUTHORIZED".equals(asset.getLicenseStatus())) {
                throw new IllegalArgumentException("素材未授权或不是图片: " + asset.getName());
            }
            if (asset.getFilePath() == null || !Files.isRegularFile(Path.of(asset.getFilePath()))) {
                throw new IllegalArgumentException("素材文件不存在: " + asset.getName());
            }
            result.add(asset);
        }
        return result;
    }

    /** 分镜手动选图允许未审核素材，仍拒绝受限素材、非图片和缺失文件。 */
    public Asset requireSelectableImage(Long assetId) {
        if (assetId == null) throw new IllegalArgumentException("素材 ID 不能为空");
        Asset asset = assetRepository.findById(assetId)
                .orElseThrow(() -> new IllegalArgumentException("素材不存在: " + assetId));
        if (!"image".equals(asset.getType())) {
            throw new IllegalArgumentException("所选素材不是图片: " + asset.getName());
        }
        if ("BLOCKED".equalsIgnoreCase(asset.getLicenseStatus())) {
            throw new IllegalArgumentException("受限素材不能选用: " + asset.getName());
        }
        if (asset.getFilePath() == null || !Files.isRegularFile(Path.of(asset.getFilePath()))) {
            throw new IllegalArgumentException("素材文件不存在: " + asset.getName());
        }
        return asset;
    }

    public List<Asset> requireReviewedImages(List<Long> assetIds) {
        List<Asset> assets = requireAuthorizedImages(assetIds);
        for (Asset asset : assets) {
            if (!hasReviewedProof(asset)) {
                throw new IllegalArgumentException("素材缺少人工审核凭证: " + asset.getName());
            }
        }
        return assets;
    }

    private boolean hasReviewedProof(Asset asset) {
        String proof = asset.getProof();
        return "AUTHORIZED".equals(asset.getLicenseStatus()) && proof != null && !proof.isBlank()
                && !proof.startsWith("LIC-BE-");
    }

    public static void addProvenance(Map<String, Object> item, Asset asset) {
        item.put("imageOrigin", AssetProvenance.origin(asset));
        item.put("description", asset.getDescription());
        item.put("sourceUrl", asset.getSourceUrl());
        item.put("generationProvider", asset.getGenerationProvider());
        item.put("generationModel", asset.getGenerationModel());
        item.put("generationJobId", asset.getGenerationJobId());
        item.put("generationSeed", asset.getGenerationSeed());
        item.put("width", asset.getWidth()); item.put("height", asset.getHeight());
        item.put("indexStatus", asset.getIndexStatus() == null ? "PENDING" : asset.getIndexStatus());
        item.put("indexError", asset.getIndexError());
    }

    public List<Map<String, Object>> allImages(String origin) {
        String filter = origin == null || origin.isBlank() ? null : AssetProvenance.normalize(origin);
        return entries().stream().filter(item -> "image".equals(item.get("type")))
                .filter(item -> filter == null || filter.equals(item.get("imageOrigin"))).toList();
    }

    @Transactional
    public synchronized void markUploadedUsed(Long assetId) {
        markUsed("upload:" + assetId);
    }

    @Transactional
    public synchronized void markRagUsed(String relativePath) {
        markUsed("rag:" + relativePath);
    }

    private void markUsed(String key) {
        AssetUsage usage = usageRepository.findById(key).orElseGet(AssetUsage::new);
        usage.setAssetKey(key);
        usage.setLastUsedAt(LocalDateTime.now());
        usage.setUseCount(usage.getUseCount() == null ? 1L : usage.getUseCount() + 1);
        usageRepository.save(usage);
    }

    private LocalDateTime latest(LocalDateTime a, LocalDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }
}
