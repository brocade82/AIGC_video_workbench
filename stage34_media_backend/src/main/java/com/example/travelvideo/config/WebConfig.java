package com.example.travelvideo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 阶段五资源映射：生成文件、RAG 素材库与工作台静态页均可通过浏览器访问。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final String dataDir;
    private final String ragAssetsDir;

    public WebConfig(
            @Value("${file.storage.base-dir:./data}") String dataDir,
            @Value("${workbench.rag-assets-dir:../stage2_text_engine/zj_wenlv_rag/assets/img}") String ragAssetsDir) {
        this.dataDir = dataDir;
        this.ragAssetsDir = ragAssetsDir;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String dataLocation = toFileUrl(dataDir);
        String ragLocation = toFileUrl(ragAssetsDir);
        registry.addResourceHandler("/data/**").addResourceLocations(dataLocation);
        registry.addResourceHandler("/rag-assets/**").addResourceLocations(ragLocation);
        registry.addResourceHandler("/stage2-materials/**").addResourceLocations(
                toFileUrl(Paths.get(ragAssetsDir).resolveSibling("user_uploads").toString()));
    }

    private String toFileUrl(String relative) {
        Path path = Paths.get(relative).toAbsolutePath().normalize();
        String url = path.toUri().toString();
        return url.endsWith("/") ? url : url + "/";
    }
}
