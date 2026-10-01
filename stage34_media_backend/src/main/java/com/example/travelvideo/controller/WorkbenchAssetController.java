package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.repository.AssetRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.service.AssetLicenseService;
import com.example.travelvideo.service.AssetCatalogService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/assets")
@CrossOrigin
public class WorkbenchAssetController {

    private final AssetRepository assetRepository;
    private final AssetLicenseService licenseService;
    private final AssetCatalogService catalogService;
    private final ProjectRepository projectRepository;
    private final ComplianceRecordRepository complianceRecordRepository;
    private final String reviewToken;
    private final Path dataRoot;

    public WorkbenchAssetController(AssetRepository assetRepository, AssetLicenseService licenseService,
                                    AssetCatalogService catalogService, ProjectRepository projectRepository,
                                    ComplianceRecordRepository complianceRecordRepository,
                                    @Value("${workbench.review-token:}") String reviewToken,
                                    @Value("${file.storage.base-dir:./data}") String dataDir) {
        this.assetRepository = assetRepository;
        this.licenseService = licenseService;
        this.catalogService = catalogService;
        this.projectRepository = projectRepository;
        this.complianceRecordRepository = complianceRecordRepository;
        this.reviewToken = reviewToken;
        this.dataRoot = Path.of(dataDir).toAbsolutePath().normalize();
    }

    @PostMapping
    public Map<String, Object> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "source", required = false) String source) throws Exception {
        String name = file.getOriginalFilename() == null
                ? "upload_" + System.currentTimeMillis() : file.getOriginalFilename();
        if (file.isEmpty()) throw new IllegalArgumentException("上传文件不能为空");
        String lower = name.toLowerCase();
        String type = lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") ? "image"
                : lower.endsWith(".wav") || lower.endsWith(".mp3") || lower.endsWith(".aac") ? "audio"
                : Set.of(".mp4", ".mov", ".webm").stream().anyMatch(lower::endsWith) ? "video" : null;
        if (type == null) throw new IllegalArgumentException("仅支持 PNG/JPG/WebP 图片、MP3/WAV/AAC 音频或 MP4/MOV/WebM 视频");
        Map<String, Object> license = licenseService.check(name, type, source);

        File dir = dataRoot.resolve("assets/uploads").toFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("无法创建素材上传目录");
        String safeName = name.replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]", "_");
        File target = new File(dir, UUID.randomUUID() + "_" + safeName);
        file.transferTo(target);

        Asset asset = new Asset();
        asset.setName(name);
        asset.setType(type);
        asset.setFilePath(target.getPath());
        asset.setSizeBytes(file.getSize());
        asset.setLicenseStatus((String) license.get("status"));
        asset.setSource(source == null ? "" : source);
        asset.setOwner((String) license.getOrDefault("owner", ""));
        asset.setScope((String) license.getOrDefault("scope", ""));
        asset.setProof((String) license.getOrDefault("proof", ""));
        asset = assetRepository.save(asset);

        Map<String, Object> result = view(asset);
        result.put("reason", license.get("reason"));
        result.put("url", "/data/assets/uploads/" + target.getName());
        return result;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Asset asset : assetRepository.findAll()) {
            result.add(view(asset));
        }
        return result;
    }

    @GetMapping("/catalog")
    public Map<String, Object> catalog(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "40") int size,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String license,
            @RequestParam(defaultValue = "false") boolean recent) {
        return catalogService.catalog(page, size, type, license, recent);
    }

    @PutMapping("/{id}/license")
    public Map<String, Object> updateLicense(@PathVariable Long id,
                                             @RequestHeader(value = "X-Review-Token", required = false) String suppliedToken,
                                             @RequestBody Map<String, String> body) {
        if (reviewToken == null || reviewToken.isBlank() || suppliedToken == null
                || !MessageDigest.isEqual(reviewToken.getBytes(StandardCharsets.UTF_8),
                suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "素材审核未配置或审核令牌无效");
        }
        String status = body.getOrDefault("status", "").toUpperCase();
        if (!Set.of("AUTHORIZED", "PENDING", "BLOCKED").contains(status)) {
            throw new IllegalArgumentException("无效的授权状态");
        }
        Asset asset = assetRepository.findById(id).orElseThrow();
        if ("AUTHORIZED".equals(status)) {
            String proof = body.getOrDefault("proof", "").trim();
            String owner = body.getOrDefault("owner", "").trim();
            String scope = body.getOrDefault("scope", "").trim();
            if (proof.length() < 8 || owner.isBlank() || scope.isBlank()) {
                throw new IllegalArgumentException("标记授权需提供凭证编号、权利人和使用范围");
            }
            asset.setProof(proof);
            asset.setOwner(owner);
            asset.setScope(scope);
        }
        asset.setLicenseStatus(status);
        assetRepository.save(asset);
        ComplianceRecord record = new ComplianceRecord();
        record.setRecordType("LICENSE");
        record.setPayload("asset:" + id);
        record.setDetail("审核状态变更为 " + status + ("AUTHORIZED".equals(status) ? "，凭证已登记" : ""));
        record.setOperator("REVIEW_TOKEN");
        complianceRecordRepository.save(record);
        return Map.of("id", String.valueOf(asset.getId()), "licenseStatus", asset.getLicenseStatus());
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        Asset asset = assetRepository.findById(id).orElseThrow();
        boolean inUse = projectRepository.findAll().stream()
                .anyMatch(project -> project.getSelectedAssetIds() != null && project.getSelectedAssetIds().contains(id));
        if (inUse) throw new IllegalArgumentException("素材正在被项目使用，请先移除项目关联");
        if (asset.getFilePath() != null) {
            new File(asset.getFilePath()).delete();
        }
        assetRepository.deleteById(id);
        return Map.of("message", "素材已删除");
    }

    private Map<String, Object> view(Asset asset) {
        Map<String, Object> item = new HashMap<>();
        item.put("id", asset.getId());
        item.put("name", asset.getName());
        item.put("type", asset.getType());
        item.put("licenseStatus", asset.getLicenseStatus());
        item.put("source", asset.getSource());
        item.put("owner", asset.getOwner());
        item.put("scope", asset.getScope());
        item.put("proof", asset.getProof());
        item.put("sizeBytes", asset.getSizeBytes());
        item.put("uploadedAt", asset.getUploadedAt());
        item.put("url", asset.getFilePath() == null ? ""
                : "/data/assets/uploads/" + new File(asset.getFilePath()).getName());
        return item;
    }
}
