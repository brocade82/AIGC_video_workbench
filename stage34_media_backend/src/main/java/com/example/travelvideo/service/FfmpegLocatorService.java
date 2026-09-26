package com.example.travelvideo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 查找 FFmpeg 可执行文件。优先使用环境变量，其次使用项目内 tools 目录。
 */
@Service
@Slf4j
public class FfmpegLocatorService {

    public String findFfmpeg() {
        String configured = System.getenv("FFMPEG_PATH");
        if (notBlank(configured) && isExecutable(configured)) {
            return configured;
        }
        String property = System.getProperty("ffmpeg.path");
        if (notBlank(property) && isExecutable(property)) {
            return property;
        }

        List<String> candidates = new ArrayList<>();
        candidates.add("../tools/ffmpeg.exe");
        candidates.add("tools/ffmpeg.exe");
        candidates.add("D:/AIGC_TEST/AIGC_video_workbench_new/tools/ffmpeg.exe");
        candidates.add("D:/AIGC_TEST/AIGC_video_workbench_new/stage34_media_backend/tools/ffmpeg.exe");
        candidates.add("C:/ffmpeg/bin/ffmpeg.exe");
        candidates.add("/usr/bin/ffmpeg");
        candidates.add("/usr/local/bin/ffmpeg");

        for (String candidate : candidates) {
            if (isExecutable(candidate)) {
                File file = new File(candidate);
                log.info("找到 FFmpeg: {}", file.getAbsolutePath());
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private boolean isExecutable(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        try {
            Path p = Paths.get(path);
            return Files.isRegularFile(p) && Files.isReadable(p);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
