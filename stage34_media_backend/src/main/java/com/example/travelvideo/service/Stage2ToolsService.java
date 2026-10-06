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
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 文旅资料仅上传文本；图片由工作台素材库统一管理，阶段二仍提供知识检索。 */
@Service
public class Stage2ToolsService {
    private static final int MAX_TEXT_BYTES = 1024 * 1024;
    private static final Set<String> TEXT_EXTENSIONS = Set.of("txt", "md", "text");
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
    public Map<?, ?> materials() { return referenceTexts(request("/api/materials", HttpMethod.GET, null)); }
    public Map<?, ?> search(Map<String, Object> body) { return request("/api/search", HttpMethod.POST, body); }
    public Map<?, ?> options() { return request("/api/options", HttpMethod.GET, null); }
    public Map<?, ?> health() { return request("/api/health", HttpMethod.GET, null); }
    public Map<?, ?> deleteMaterial(String kind, String filename) {
        if (!"text".equals(kind)) throw new IllegalArgumentException("文旅资料仅管理文本，图片请在素材库管理");
        String path = UriComponentsBuilder.fromPath("/api/materials/{kind}/{filename}")
                .encode().buildAndExpand(kind, filename).toUriString();
        return request(path, HttpMethod.DELETE, null);
    }
    public Map<?, ?> upload(List<MultipartFile> files) throws IOException {
        if (files.isEmpty() || files.size() > 20) throw new IllegalArgumentException("每次请选择 1-20 个文件");
        var parts = new LinkedMultiValueMap<String, Object>();
        for (MultipartFile file : files) {
            String filename = file.getOriginalFilename();
            if (!isTextFilename(filename)) throw new IllegalArgumentException("文旅资料只支持 TXT、MD、TEXT 文本；图片、音频和视频请上传到素材库");
            if (file.isEmpty() || file.getSize() > MAX_TEXT_BYTES) throw new IllegalArgumentException("参考文本不能为空，每个文件不得超过 1 MB");
            byte[] content = file.getBytes();
            requireText(content);
            var resource = new ByteArrayResource(content) {
                @Override public String getFilename() { return file.getOriginalFilename(); }
            };
            parts.add("files", resource);
        }
        var headers = new HttpHeaders(); headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return referenceTexts(exchange(url("/api/upload-materials"), HttpMethod.POST, new HttpEntity<>(parts, headers)));
    }

    private static boolean isTextFilename(String filename) {
        if (filename == null) return false;
        int dot = filename.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(filename.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static void requireText(byte[] content) {
        for (Charset charset : List.of(StandardCharsets.UTF_8, Charset.forName("GBK"))) {
            try {
                String text = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
                if (text.indexOf('\0') >= 0) throw new IllegalArgumentException("参考文本不能包含二进制内容");
                if (text.replace("\uFEFF", "").isBlank()) throw new IllegalArgumentException("参考文本不能为空");
                return;
            } catch (CharacterCodingException ignored) { }
        }
        throw new IllegalArgumentException("参考文本应使用 UTF-8 或 GBK 编码");
    }

    private static Map<String, Object> referenceTexts(Map<?, ?> response) {
        if (!(response.get("data") instanceof List<?> records)) throw new IllegalStateException("阶段二返回的参考资料列表格式无效");
        var texts = new ArrayList<Map<?, ?>>();
        long legacyImages = 0;
        for (Object record : records) {
            if (!(record instanceof Map<?, ?> item)) continue;
            if ("text".equals(item.get("kind"))) texts.add(item);
            else if ("image".equals(item.get("kind"))) legacyImages++;
        }
        var result = new LinkedHashMap<String, Object>();
        response.forEach((key, value) -> result.put(String.valueOf(key), value));
        result.put("data", texts);
        result.put("legacyImageCount", legacyImages);
        return result;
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
