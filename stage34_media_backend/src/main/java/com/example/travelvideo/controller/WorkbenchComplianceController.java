package com.example.travelvideo.controller;

import com.example.travelvideo.entity.ComplianceRecord;
import com.example.travelvideo.repository.ComplianceRecordRepository;
import com.example.travelvideo.service.AssetLicenseService;
import com.example.travelvideo.service.CopyrightWatermarkService;
import com.example.travelvideo.service.SafetyService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/compliance")
@CrossOrigin
public class WorkbenchComplianceController {

    private final CopyrightWatermarkService watermarkService;
    private final AssetLicenseService licenseService;
    private final SafetyService safetyService;
    private final ComplianceRecordRepository recordRepository;

    public WorkbenchComplianceController(
            CopyrightWatermarkService watermarkService,
            AssetLicenseService licenseService,
            SafetyService safetyService,
            ComplianceRecordRepository recordRepository) {
        this.watermarkService = watermarkService;
        this.licenseService = licenseService;
        this.safetyService = safetyService;
        this.recordRepository = recordRepository;
    }

    @PostMapping("/watermark/embed")
    public Map<String, Object> embedWatermark(
            @RequestParam("image") MultipartFile image,
            @RequestParam(value = "payload", required = false) String payload,
            @RequestParam(value = "projectId", required = false) Long projectId) throws Exception {
        String actual = payload == null || payload.isBlank()
                ? "ZJTV|P" + (projectId == null ? 0 : projectId) + "|WM|"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"))
                : payload;
        Map<String, Object> embedded = watermarkService.embed(image.getBytes(), actual);
        File dir = new File("data/compliance");
        Files.createDirectories(dir.toPath());
        File target = new File(dir, "watermark_" + System.currentTimeMillis() + ".png");
        Files.write(target.toPath(), (byte[]) embedded.get("image"));

        saveRecord("WATERMARK", projectId, null, actual,
                String.valueOf(embedded.get("digest")), "图片水印嵌入完成");

        Map<String, Object> result = new HashMap<>();
        result.put("url", "/data/compliance/" + target.getName());
        result.put("payload", actual);
        result.put("digest", embedded.get("digest"));
        result.put("algorithm", "LSB-PIXEL");
        return result;
    }

    @PostMapping("/watermark/verify")
    public Map<String, Object> verifyWatermark(@RequestParam("image") MultipartFile image) throws Exception {
        Map<String, Object> result = watermarkService.verify(image.getBytes());
        saveRecord("WATERMARK", null, null,
                String.valueOf(result.getOrDefault("payload", "")),
                String.valueOf(result.getOrDefault("digest", "")),
                Boolean.TRUE.equals(result.get("valid")) ? "检测到水印格式（不证明权属）" : "未检测到水印格式");
        return result;
    }

    @PostMapping("/assets/check")
    public Map<String, Object> checkAsset(@RequestBody Map<String, String> body) {
        Map<String, Object> result = licenseService.check(
                body.getOrDefault("name", ""),
                body.getOrDefault("type", "image"),
                body.getOrDefault("source", ""));
        saveRecord("LICENSE", null, null, body.getOrDefault("name", ""),
                "", String.valueOf(result.get("reason")));
        return result;
    }

    @PostMapping("/safety/text")
    public Map<String, Object> checkText(@RequestBody Map<String, String> body) {
        String text = body.getOrDefault("text", "");
        List<Map<String, String>> findings = safetyService.checkTextDetailed(text);
        Map<String, Object> result = new HashMap<>();
        result.put("findings", findings);
        result.put("safe", findings.isEmpty());
        saveRecord("SAFETY", null, null, "",
                "", "文本安全检测：" + findings.size() + " 项提示");
        return result;
    }

    @PostMapping("/safety/visual")
    public Map<String, Object> checkVisual(@RequestBody Map<String, String> body) {
        String prompt = body.getOrDefault("prompt", "");
        List<Map<String, String>> findings = safetyService.checkVisualPrompt(prompt);
        Map<String, Object> result = new HashMap<>();
        result.put("findings", findings);
        result.put("safe", findings.isEmpty());
        saveRecord("SAFETY", null, null, "", "", "画面提示词检测：" + findings.size() + " 项提示");
        return result;
    }

    @GetMapping("/summary")
    public Map<String, Long> summary() {
        return Map.of(
                "watermarkRecords", recordRepository.countByRecordType("WATERMARK"),
                "safetyChecks", recordRepository.countByRecordType("SAFETY"),
                "licenseChecks", recordRepository.countByRecordType("LICENSE"),
                "auditRecords", recordRepository.countByRecordType("AUDIT"));
    }

    @GetMapping("/records")
    public List<ComplianceRecord> records() {
        return recordRepository.findTop30ByOrderByIdDesc();
    }

    private void saveRecord(String type, Long projectId, Integer shotSeq, String payload, String digest, String detail) {
        ComplianceRecord record = new ComplianceRecord();
        record.setRecordType(type);
        record.setProjectId(projectId);
        record.setShotSeq(shotSeq);
        record.setPayload(payload);
        record.setDigest(digest);
        record.setDetail(detail);
        record.setOperator("API");
        recordRepository.save(record);
    }
}
