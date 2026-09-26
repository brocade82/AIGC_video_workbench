package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 将已验证的临时成片安全发布为正式文件，避免失败任务覆盖上一版成片。
 */
@Service
public class SafeMediaOutputService {

    public Path stagingPath(Path finalPath, Long jobId) {
        Path normalizedFinal = finalPath.toAbsolutePath().normalize();
        String jobSuffix = jobId == null ? "unknown" : jobId.toString();
        return normalizedFinal.resolveSibling("final.rendering." + jobSuffix + ".mp4");
    }

    public void promote(Path stagingPath, Path finalPath) throws IOException {
        Path staging = stagingPath.toAbsolutePath().normalize();
        Path destination = finalPath.toAbsolutePath().normalize();
        if (!staging.getParent().equals(destination.getParent())) {
            throw new IOException("临时成片与正式成片必须位于同一目录");
        }
        if (!Files.isRegularFile(staging) || Files.size(staging) == 0) {
            throw new IOException("待发布的临时成片不存在或为空: " + staging);
        }

        try {
            Files.move(staging, destination,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(staging, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public void discardStaging(Path stagingPath) throws IOException {
        if (stagingPath == null) {
            return;
        }
        Path staging = stagingPath.toAbsolutePath().normalize();
        String fileName = staging.getFileName().toString();
        if (!fileName.startsWith("final.rendering.") || !fileName.endsWith(".mp4")) {
            throw new IOException("拒绝删除非渲染临时文件: " + staging);
        }
        Files.deleteIfExists(staging);
    }
}
