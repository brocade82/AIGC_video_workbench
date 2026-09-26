package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.repository.AssetRepository;
import com.example.travelvideo.service.AssetLicenseService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/assets")
@CrossOrigin
public class WorkbenchAssetController {

    private final AssetRepository assetRepository;
    private final AssetLicenseService licenseService;

    public WorkbenchAssetController(AssetRepository assetRepository, AssetLicenseService licenseService) {
        this.assetRepository = assetRepository;
        this.licenseService = licenseService;
    }

    @PostMapping
    public Map<String, Object> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "source", required = false) String source) throws Exception {
        String name = file.getOriginalFilename() == null
                ? "upload_" + System.currentTimeMillis() : file.getOriginalFilename();
        String lower = name.toLowerCase();
        String type = lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") ? "image"
                : lower.endsWith(".wav") || lower.endsWith(".mp3") || lower.endsWith(".aac") ? "audio"
                : "video";
        Map<String, Object> license = licenseService.check(name, type, source);

        File dir = new File("data/assets/uploads");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String safeName = name.replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]", "_");
        File target = new File(dir, System.currentTimeMillis() + "_" + safeName);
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

        Map<String, Object> result = new HashMap<>();
        result.put("id", asset.getId());
        result.put("name", asset.getName());
        result.put("type", asset.getType());
        result.put("licenseStatus", asset.getLicenseStatus());
        result.put("source", asset.getSource());
        result.put("owner", asset.getOwner());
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

    @PutMapping("/{id}/license")
    public Map<String, Object> updateLicense(@PathVariable Long id, @RequestBody Map<String, String> body) {
        Asset asset = assetRepository.findById(id).orElseThrow();
        asset.setLicenseStatus(body.getOrDefault("status", asset.getLicenseStatus()));
        assetRepository.save(asset);
        return Map.of("id", String.valueOf(asset.getId()), "licenseStatus", asset.getLicenseStatus());
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        Asset asset = assetRepository.findById(id).orElseThrow();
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
