package com.example.travelvideo.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.*;

/** 编辑参考图独立保存，使用不可构造路径的标识；重试时继续读取原上传文件。 */
@Service
public class ImageGenerationInputService {
    private final Path root;
    public ImageGenerationInputService(@Value("${file.storage.base-dir:./data}") String dataDir) {
        root = Path.of(dataDir).toAbsolutePath().normalize().resolve("assets/ai/inputs");
    }
    public Map<String, Object> save(MultipartFile file) throws Exception {
        if (file == null || file.isEmpty() || file.getSize() > 20 * 1024 * 1024)
            throw new IllegalArgumentException("参考图或遮罩需为不超过 20MB 的 PNG/JPG 图片");
        try (var stream = ImageIO.createImageInputStream(file.getInputStream())) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IllegalArgumentException("无法读取图片，请上传 PNG/JPG");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                String format = reader.getFormatName();
                if (!Set.of("png", "jpeg", "jpg").contains(format.toLowerCase(Locale.ROOT)))
                    throw new IllegalArgumentException("仅支持 PNG/JPG 图片");
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 8192 || height > 8192 || (long) width * height > 32_000_000)
                    throw new IllegalArgumentException("参考图尺寸不能超过 8192 边长或 3200 万像素");
                var image = reader.read(0); String id = UUID.randomUUID().toString();
                Files.createDirectories(root);
                Path destination = root.resolve(id + ".png");
                if (!ImageIO.write(image, "png", destination.toFile())) throw new java.io.IOException("保存参考图失败");
                return Map.of("id", id, "url", AssetProvenance.url(destination.toString()), "width", width, "height", height,
                        "name", Objects.toString(file.getOriginalFilename(), "参考图"));
            } finally { reader.dispose(); }
        }
    }
    public Path resolve(String id) {
        if (id == null || !id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))
            throw new IllegalArgumentException("上传图片标识无效");
        Path file = root.resolve(id + ".png");
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("参考图或遮罩已丢失，请重新上传");
        return file;
    }
}
