package com.example.travelvideo.provider;

import com.example.travelvideo.config.WenlvApiProperties;
import com.example.travelvideo.dto.GenerateRequestDto;
import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.dto.OptionsResponseDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 项目A（浙江文旅AI生成系统）API提供者
 * 替换Gemini作为默认AI API
 */
@Service
@Qualifier("wenlvAIProvider")
@Slf4j
public class WenlvAIProvider implements AIProvider {

    private final WenlvApiProperties apiProperties;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    // 缓存：destination+theme+duration -> API响应
    private final Map<String, GenerateResponseDto> responseCache = new ConcurrentHashMap<>();

    public WenlvAIProvider(WenlvApiProperties apiProperties) {
        this.apiProperties = apiProperties;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Math.min(apiProperties.getTimeoutMs(), 30_000));
        requestFactory.setReadTimeout(apiProperties.getTimeoutMs());
        this.restTemplate = new RestTemplate(requestFactory);
        this.objectMapper = new ObjectMapper();
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().setContentType(
                    new MediaType(MediaType.APPLICATION_JSON, java.nio.charset.StandardCharsets.UTF_8));
            request.getHeaders().setAccept(
                    java.util.Collections.singletonList(new MediaType(MediaType.APPLICATION_JSON, java.nio.charset.StandardCharsets.UTF_8)));
            return execution.execute(request, body);
        });
    }

    @Override
    public String generateText(String prompt) {
        // 对于通用文本生成，使用默认参数调用项目A API
        return callGenerateApi("杭州", "通用文本", 60).getCopywriting();
    }

    /**
     * 生成旅游视频脚本（调用项目A的文案分镜生成API）
     * 对应GeminiAIProvider.generateTravelScript方法
     *
     * @param destination 旅游目的地（城市）
     * @param theme 视频主题
     * @param duration 视频时长（秒）
     * @return 生成的脚本文本
     */
    public String generateTravelScript(String destination, String theme, int duration) {
        String cacheKey = generateCacheKey(destination, theme, duration);

        GenerateResponseDto response = responseCache.get(cacheKey);
        if (response == null) {
            response = callGenerateApi(destination, theme, duration);
            responseCache.put(cacheKey, response);
        }

        return response.getCopywriting();
    }

    /**
     * 生成视频分镜（调用项目A的文案分镜生成API）
     * 对应GeminiAIProvider.generateStoryboard方法
     *
     * @param script 原始脚本（可能未使用，因为API已包含分镜）
     * @param sceneCount 场景数量（可能未使用，因为API已确定分镜数量）
     * @return 分镜JSON字符串
     */
    public String generateStoryboard(String script, int sceneCount) {
        // 从缓存中获取响应，如果没有则生成
        // 注意：这里假设脚本参数与之前的调用匹配，但可能不准确
        // 更好的方式是解析script提取destination, theme, duration，但为了简单起见，
        // 我们尝试从缓存中获取最后一次调用的响应

        if (responseCache.isEmpty()) {
            // 没有缓存，调用API（使用默认参数）
            GenerateResponseDto response = callGenerateApi("杭州", "自然风光", 60);
            return convertStoryboardToJson(response.getStoryboard());
        }

        // 使用第一个缓存条目（简单实现）
        GenerateResponseDto response = responseCache.values().iterator().next();
        return convertStoryboardToJson(response.getStoryboard());
    }

    /**
     * 直接调用项目A的文案分镜生成API，返回完整响应
     *
     * @param city 城市
     * @param scenicSpot 景区
     * @param theme 主题
     * @param targetAudience 目标人群
     * @param videoStyle 视频风格
     * @param duration 视频时长（字符串，如"60s"）
     * @param customMaterials 自定义素材
     * @return 完整生成响应
     */
    public GenerateResponseDto generateFullStoryboard(
            String city,
            String scenicSpot,
            String theme,
            String targetAudience,
            String videoStyle,
            String duration,
            String customMaterials) {

        return generateFullStoryboard(city, scenicSpot, theme, targetAudience, videoStyle,
                duration, customMaterials, "16:9");
    }

    public GenerateResponseDto generateFullStoryboard(
            String city, String scenicSpot, String theme, String targetAudience, String videoStyle,
            String duration, String customMaterials, String aspectRatio) {

        return generateFullStoryboard(city, scenicSpot, theme, targetAudience, videoStyle,
                duration, customMaterials, aspectRatio, "zh");
    }

    public GenerateResponseDto generateFullStoryboard(
            String city, String scenicSpot, String theme, String targetAudience, String videoStyle,
            String duration, String customMaterials, String aspectRatio, String voiceLanguage) {

        return generateFullStoryboard(city, scenicSpot, theme, targetAudience, videoStyle, duration,
                customMaterials, aspectRatio, voiceLanguage, null, null, null, "full");
    }

    public GenerateResponseDto generateFullStoryboard(
            String city, String scenicSpot, String theme, String targetAudience, String videoStyle,
            String duration, String customMaterials, String aspectRatio, String voiceLanguage,
            com.fasterxml.jackson.databind.JsonNode contentPlan, String copywriting, String title, String mode) {

        GenerateRequestDto requestDto = new GenerateRequestDto();
        requestDto.setCity(city);
        requestDto.setScenicSpot(scenicSpot != null ? scenicSpot : "");
        requestDto.setTheme(theme);
        requestDto.setTargetAudience(targetAudience);
        requestDto.setVideoStyle(videoStyle);
        requestDto.setDuration(com.example.travelvideo.service.VideoDurationSettings.stage2Duration(duration));
        requestDto.setCustomMaterials(com.example.travelvideo.service.VideoDurationSettings.stage2Materials(duration, customMaterials));
        requestDto.setAspectRatio(aspectRatio);
        requestDto.setVoiceLanguage(com.example.travelvideo.service.VoiceLanguage.normalize(voiceLanguage));
        requestDto.setTargetDurationSeconds(com.example.travelvideo.service.VideoDurationSettings.seconds(duration));
        requestDto.setContentPlanOverride(contentPlan == null ? null : objectMapper.convertValue(contentPlan,
                new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {}));
        requestDto.setCopywritingOverride(copywriting);
        requestDto.setTitleOverride(title);
        requestDto.setGenerationMode(mode);

        String url = apiProperties.getBaseUrl() + apiProperties.getGeneratePath();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setAccept(java.util.Collections.singletonList(MediaType.APPLICATION_JSON));

            HttpEntity<GenerateRequestDto> requestEntity = new HttpEntity<>(requestDto, headers);

            log.info("调用项目A API: {}", url);
            log.debug("请求参数: {}", requestDto);

            com.example.travelvideo.service.GenerationInputRecorder.submitted(requestDto);
            ResponseEntity<String> responseEntity = restTemplate.postForEntity(
                    url, requestEntity, String.class);

            if (responseEntity.getStatusCode().is2xxSuccessful()) {
                String body = responseEntity.getBody();
                if (body == null || body.isBlank()) throw new IllegalArgumentException("阶段二返回为空");
                GenerateResponseDto response = objectMapper.readValue(body, GenerateResponseDto.class);
                response.setRawResponseJson(body);
                com.example.travelvideo.service.GenerationInputRecorder.response(objectMapper.readTree(body));
                log.info("项目A API调用成功，生成标题: {}", response.getTitle());
                return response;
            } else {
                throw new RuntimeException("项目A API返回错误状态: " + responseEntity.getStatusCode());
            }
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("项目A API HTTP错误: {}, 响应: {}", e.getStatusCode(), e.getResponseBodyAsString());
            try {
                var detail = objectMapper.readTree(e.getResponseBodyAsString()).path("detail");
                if ("NARRATION_TIMING_BUDGET".equals(detail.path("code").asText())) {
                    var issues = detail.path("issues").isArray()
                            ? objectMapper.convertValue(detail.path("issues"), java.util.List.class) : java.util.List.of();
                    throw new Stage2NarrationBudgetException(detail.path("message").asText("旁白预算未通过"), issues, e);
                }
            } catch (Stage2NarrationBudgetException budget) {
                throw budget;
            } catch (Exception ignored) {
                // 保留旧阶段二的字符串错误及非 JSON 错误处理。
            }
            throw new RuntimeException(stage2FailureMessage(e), e);
        } catch (Exception e) {
            log.error("项目A API调用异常", e);
            throw new RuntimeException("项目A API调用异常: " + e.getMessage(), e);
        }
    }

    private String stage2FailureMessage(org.springframework.web.client.RestClientResponseException error) {
        String detail = error.getResponseBodyAsString();
        try {
            var parsed = objectMapper.readTree(detail);
            if (parsed != null && parsed.path("detail").isTextual()) detail = parsed.path("detail").asText();
            else if (parsed != null && parsed.path("detail").path("message").isTextual()) {
                detail = parsed.path("detail").path("message").asText();
            }
        } catch (Exception ignored) {
            // 代理返回非 JSON 时仍可识别明确的认证错误。
        }
        String lower = detail.toLowerCase(java.util.Locale.ROOT);
        if (error.getStatusCode().value() == 401 || lower.contains("authentication_error")
                || lower.contains("authentication fails")
                || lower.matches("(?s).*error code:\\s*401\\b.*")) {
            return "阶段二文案模型认证失败（401）：请检查项目根目录 .env 的 LLM_API_KEY，并完整重启阶段二以加载最新配置；仅重启阶段三四不会更新阶段二密钥。";
        }
        return "阶段二接口调用失败（HTTP " + error.getStatusCode().value() + "）：" + detail;
    }

    /**
     * 获取可选项列表
     *
     * @return 选项列表响应
     */
    public OptionsResponseDto getOptions() {
        String url = apiProperties.getBaseUrl() + apiProperties.getOptionsPath();

        try {
            ResponseEntity<OptionsResponseDto> responseEntity = restTemplate.getForEntity(
                    url, OptionsResponseDto.class);

            if (responseEntity.getStatusCode().is2xxSuccessful()) {
                return responseEntity.getBody();
            } else {
                throw new RuntimeException("获取选项列表失败: " + responseEntity.getStatusCode());
            }
        } catch (Exception e) {
            log.error("获取选项列表异常", e);
            throw new RuntimeException("获取选项列表异常: " + e.getMessage(), e);
        }
    }

    /**
     * 健康检查
     *
     * @return 是否健康
     */
    public boolean healthCheck() {
        String url = apiProperties.getBaseUrl() + apiProperties.getHealthPath();

        try {
            ResponseEntity<String> responseEntity = restTemplate.getForEntity(url, String.class);
            return responseEntity.getStatusCode().is2xxSuccessful();
        } catch (Exception e) {
            log.warn("项目A健康检查失败: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 清空缓存
     */
    public void clearCache() {
        responseCache.clear();
    }

    // ========== 私有方法 ==========

    private GenerateResponseDto callGenerateApi(String destination, String theme, int duration) {
        // 将duration秒转换为项目A的duration字符串格式
        String durationStr;
        if (duration <= 15) {
            durationStr = "15s";
        } else if (duration <= 30) {
            durationStr = "30s";
        } else if (duration <= 60) {
            durationStr = "60s";
        } else if (duration <= 90) {
            durationStr = "90s";
        } else {
            durationStr = "3min";
        }

        // 使用默认值填充其他参数
        return generateFullStoryboard(
                destination,          // city
                "",                  // scenicSpot
                theme,               // theme
                "年轻人",             // targetAudience（默认）
                "唯美抒情",          // videoStyle（默认）
                durationStr,         // duration
                ""                   // customMaterials
        );
    }

    private String generateCacheKey(String destination, String theme, int duration) {
        return destination + "|" + theme + "|" + duration;
    }

    private String convertStoryboardToJson(java.util.List<GenerateResponseDto.StoryboardShotDto> storyboard) {
        try {
            return objectMapper.writeValueAsString(storyboard);
        } catch (Exception e) {
            log.error("分镜转换为JSON失败", e);
            return "[]";
        }
    }
}
