package com.example.travelvideo.controller;

import com.example.travelvideo.dto.ImageRequestDto;
import com.example.travelvideo.dto.ImageResponseDto;
import com.example.travelvideo.provider.ImageProvider;
import com.example.travelvideo.service.FileValidationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 图片生成控制器
 * 提供单张和批量文生图 REST API
 */
@RestController
@RequestMapping("/api/images")
@CrossOrigin
@Slf4j
public class ImageGenerationController {

    private final ImageProvider imageProvider;
    private final FileValidationService fileValidationService;

    public ImageGenerationController(
            @Qualifier("baiduImageProvider") ImageProvider imageProvider,
            FileValidationService fileValidationService
    ) {
        this.imageProvider = imageProvider;
        this.fileValidationService = fileValidationService;
    }

    /**
     * 生成单张图片
     *
     * POST /api/images/generate
     * Body: { "prompt": "...", "style": "...", "outputDir": "..." }
     */
    @PostMapping("/generate")
    public ImageResponseDto generateSingle(@RequestBody ImageRequestDto request) throws Exception {
        String prompt = request.getPrompt();
        if (prompt == null || prompt.trim().isEmpty()) {
            throw new IllegalArgumentException("prompt 不能为空");
        }

        String outputDir = resolveOutputDir(request.getOutputDir(), "images");
        String fileName = "gen_" + UUID.randomUUID().toString().substring(0, 8) + ".png";
        String outputPath = Paths.get(outputDir, fileName).toString();

        String generatedPath = imageProvider.generate(prompt, outputPath);
        fileValidationService.validateImageFile(generatedPath);

        ImageResponseDto response = new ImageResponseDto();
        response.setImages(List.of(generatedPath));
        response.setTotalCount(1);
        response.setSuccessCount(1);
        log.info("单张图片生成完成: {}", generatedPath);
        return response;
    }

    /**
     * 批量生成图片
     *
     * POST /api/images/generate-batch
     * Body: { "prompts": ["...", "..."], "count": 5, "style": "...", "outputDir": "..." }
     *
     * 当 prompts 有值时，按 prompts 列表逐张生成；
     * 当 prompts 为空但 prompt 有值时，按 prompt + count 生成 count 张。
     */
    @PostMapping("/generate-batch")
    public ImageResponseDto generateBatch(@RequestBody ImageRequestDto request) throws Exception {
        List<String> promptList = buildPromptList(request);
        if (promptList.isEmpty()) {
            throw new IllegalArgumentException("prompt 或 prompts 必须提供");
        }

        String outputDir = resolveOutputDir(request.getOutputDir(), "images");
        String style = request.getStyle();

        List<String> images = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int successCount = 0;

        for (int i = 0; i < promptList.size(); i++) {
            String prompt = promptList.get(i);
            // 附加风格到提示词
            String finalPrompt = (style != null && !style.trim().isEmpty())
                    ? prompt + "，" + style + "风格"
                    : prompt;

            String fileName = "gen_" + UUID.randomUUID().toString().substring(0, 8) + "_" + i + ".png";
            String outputPath = Paths.get(outputDir, fileName).toString();

            try {
                String generatedPath = imageProvider.generate(finalPrompt, outputPath);
                fileValidationService.validateImageFile(generatedPath);
                images.add(generatedPath);
                successCount++;
                errors.add(null);
                log.info("批量文生图 [{}/{}] 完成: {}", i + 1, promptList.size(), generatedPath);
            } catch (Exception e) {
                log.error("批量文生图 [{}/{}] 失败: {}", i + 1, promptList.size(), e.getMessage());
                images.add(null);
                errors.add("图片 " + (i + 1) + " 生成失败: " + e.getMessage());
            }
        }

        ImageResponseDto response = new ImageResponseDto();
        response.setImages(images);
        response.setTotalCount(promptList.size());
        response.setSuccessCount(successCount);
        response.setErrors(errors);
        log.info("批量文生图完成: 成功 {}/{}", successCount, promptList.size());
        return response;
    }

    /**
     * 构建提示词列表
     */
    private List<String> buildPromptList(ImageRequestDto request) {
        List<String> prompts = request.getPrompts();
        if (prompts != null && !prompts.isEmpty()) {
            return prompts;
        }
        String prompt = request.getPrompt();
        if (prompt != null && !prompt.trim().isEmpty()) {
            List<String> result = new ArrayList<>();
            int count = Math.max(1, request.getCount());
            for (int i = 0; i < count; i++) {
                result.add(prompt);
            }
            return result;
        }
        return List.of();
    }

    /**
     * 解析输出目录
     */
    private String resolveOutputDir(String userDir, String subDir) {
        if (userDir != null && !userDir.trim().isEmpty()) {
            File dir = new File(userDir);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            return userDir;
        }
        String dateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String dir = "./data/" + subDir + "/batch_" + dateStr;
        new File(dir).mkdirs();
        return dir;
    }
}