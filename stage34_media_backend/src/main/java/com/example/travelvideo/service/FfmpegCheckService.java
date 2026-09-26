package com.example.travelvideo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * FFmpeg 检查服务：使用 FfmpegLocatorService 统一查找 FFmpeg。
 */
@Service
@Slf4j
public class FfmpegCheckService {

    private final FfmpegLocatorService locatorService;

    public FfmpegCheckService(FfmpegLocatorService locatorService) {
        this.locatorService = locatorService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void checkFfmpegAvailability() {
        if (isFfmpegAvailable()) {
            log.info("FFmpeg 已安装，视频合成功能可用: {}", locatorService.findFfmpeg());
        } else {
            log.warn("FFmpeg 未找到，请设置 FFMPEG_PATH 或使用 tools/ffmpeg.exe");
        }
    }

    public boolean isFfmpegAvailable() {
        return locatorService.findFfmpeg() != null;
    }
}
