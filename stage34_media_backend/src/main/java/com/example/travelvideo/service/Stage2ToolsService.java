package com.example.travelvideo.service;

import com.example.travelvideo.config.WenlvApiProperties;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 通过工作台访问阶段二上传、检索，沿用同一服务地址和超时。 */
@Service
public class Stage2ToolsService {
    private final WenlvApiProperties config;
    private final RestTemplate client;
    public Stage2ToolsService(WenlvApiProperties config) {
        this.config = config;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.min(config.getTimeoutMs(), 30_000));
        factory.setReadTimeout(config.getTimeoutMs());
        client = new RestTemplate(factory);
    }
    private String url(String path) { return config.getBaseUrl().replaceAll("/$", "") + path; }
    public Map<?, ?> materials() { return request("/api/materials", HttpMethod.GET, null); }
    public Map<?, ?> search(Map<String, Object> body) { return request("/api/search", HttpMethod.POST, body); }
    public Map<?, ?> options() { return request("/api/options", HttpMethod.GET, null); }
    public Map<?, ?> health() { return request("/api/health", HttpMethod.GET, null); }
    public Map<?, ?> deleteMaterial(String kind, String filename) {
        String path = UriComponentsBuilder.fromPath("/api/materials/{kind}/{filename}")
                .encode().buildAndExpand(kind, filename).toUriString();
        return request(path, HttpMethod.DELETE, null);
    }
    public Map<?, ?> upload(List<MultipartFile> files) throws IOException {
        if (files.isEmpty() || files.size() > 20) throw new IllegalArgumentException("每次请选择 1-20 个文件");
        var parts = new LinkedMultiValueMap<String, Object>();
        for (MultipartFile file : files) {
            if (file.isEmpty() || file.getSize() > 20 * 1024 * 1024) throw new IllegalArgumentException("素材不能为空，每个文件不得超过 20 MB");
            var resource = new ByteArrayResource(file.getBytes()) {
                @Override public String getFilename() { return file.getOriginalFilename(); }
            };
            parts.add("files", resource);
        }
        var headers = new HttpHeaders(); headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return exchange(url("/api/upload-materials"), HttpMethod.POST, new HttpEntity<>(parts, headers));
    }
    private Map<?, ?> request(String path, HttpMethod method, Object body) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        return exchange(url(path), method, new HttpEntity<>(body, headers));
    }
    private Map<?, ?> exchange(String address, HttpMethod method, HttpEntity<?> entity) {
        try {
            Map<?, ?> body = client.exchange(java.net.URI.create(address), method, entity, Map.class).getBody();
            if (body == null) throw new IllegalStateException("阶段二返回了空响应");
            return body;
        } catch (RestClientResponseException e) {
            String detail = e.getResponseBodyAsString();
            try {
                var parsed = new com.fasterxml.jackson.databind.ObjectMapper().readTree(detail);
                if (parsed.has("detail")) detail = parsed.get("detail").asText();
            } catch (Exception ignored) { }
            if (e.getStatusCode().is4xxClientError()) throw new IllegalArgumentException(detail, e);
            throw new IllegalStateException("阶段二处理失败：" + detail, e);
        } catch (org.springframework.web.client.ResourceAccessException e) {
            throw new IllegalStateException("阶段二服务不可用，请启动阶段二后重试", e);
        }
    }
}
