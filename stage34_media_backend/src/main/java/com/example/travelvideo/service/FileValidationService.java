package com.example.travelvideo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 文件验证服务
 * 验证 AI 生成的文件是否符合要求：
 * 1. 文件存在
 * 2. 文件大小 > 0
 * 3. 文件格式正确（通过扩展名检查）
 */
@Service
@Slf4j
public class FileValidationService {

    /**
     * 验证单个文件
     *
     * @param filePath 文件路径
     * @param fileType 文件类型描述（如图片、音频、视频）
     * @throws IOException 文件验证失败
     */
    public void validateFile(String filePath, String fileType) throws IOException {
        log.info("开始验证 {} 文件: {}", fileType, filePath);

        // 1. 检查文件是否存在
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) {
            throw new IOException(fileType + " 文件不存在: " + filePath);
        }

        // 2. 检查文件大小 > 0
        long fileSize = Files.size(path);
        if (fileSize == 0) {
            throw new IOException(fileType + " 文件大小为 0: " + filePath);
        }

        // 3. 检查文件扩展名
        String fileName = path.getFileName().toString();
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex == -1) {
            throw new IOException(fileType + " 文件缺少扩展名: " + filePath);
        }

        String extension = fileName.substring(dotIndex).toLowerCase();
        boolean validExtension = switch (fileType) {
            case "图片" -> extension.matches("\\.(png|jpg|jpeg|webp|bmp)");
            case "音频" -> extension.matches("\\.(wav|mp3|aac|ogg|flac|m4a)");
            case "视频" -> extension.matches("\\.(mp4|avi|mov|mkv|webm)");
            default -> true;
        };

        if (!validExtension) {
            throw new IOException(fileType + " 文件扩展名不匹配: " + filePath + " (" + extension + ")");
        }

        log.info("{} 文件验证通过: {} ({} bytes)", fileType, filePath, fileSize);
    }

    /**
     * 验证图片文件（PNG、JPG 等）
     */
    public void validateImageFile(String filePath) throws IOException {
        Path path = Paths.get(filePath);
        long size = Files.size(path);
        if (size < 1024) {
            throw new IOException("图片文件过小，可能损坏: " + filePath + " (" + size + " bytes)");
        }
        validateFile(filePath, "图片");
    }

    /**
     * 验证音频文件（WAV、MP3 等）
     */
    public void validateAudioFile(String filePath) throws IOException {
        Path path = Paths.get(filePath);
        long size = Files.size(path);
        if (size < 1024) {
            throw new IOException("音频文件过小，可能损坏: " + filePath + " (" + size + " bytes)");
        }
        validateFile(filePath, "音频");
    }

    /**
     * 验证视频文件（MP4 等）
     */
    public void validateVideoFile(String filePath) throws IOException {
        Path path = Paths.get(filePath);
        long size = Files.size(path);
        if (size < 10240) {
            throw new IOException("视频文件过小，可能损坏: " + filePath + " (" + size + " bytes)");
        }
        validateFile(filePath, "视频");
    }

    /**
     * 批量验证文件
     *
     * @param filePaths 文件路径列表
     * @param fileType  文件类型
     * @throws IOException 如果有任何文件验证失败
     */
    public void validateFiles(java.util.List<String> filePaths, String fileType) throws IOException {
        for (String filePath : filePaths) {
            validateFile(filePath, fileType);
        }
    }
}