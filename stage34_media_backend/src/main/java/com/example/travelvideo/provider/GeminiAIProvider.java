package com.example.travelvideo.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
@ConditionalOnProperty(name = "gemini.api-key")
@Qualifier("geminiAIProvider")
public class GeminiAIProvider implements AIProvider {

    private final String apiKey;
    private final String model;

    private HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public GeminiAIProvider(
            @Value("${gemini.api-key}") String apiKey,
            @Value("${gemini.model:gemini-3.7-flash}") String model) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "Gemini API Key 未配置，请设置环境变量 GEMINI_API_KEY"
            );
        }

        this.apiKey = apiKey;
        this.model = model;

        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String generateText(String prompt) {

        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("prompt 不能为空");
        }

        return callGemini(prompt);
    }

    public String generateTravelScript(
            String destination,
            String theme,
            int duration) {

        if (destination == null || destination.isBlank()) {
            throw new IllegalArgumentException("destination 不能为空");
        }

        if (theme == null || theme.isBlank()) {
            throw new IllegalArgumentException("theme 不能为空");
        }

        if (duration <= 0) {
            throw new IllegalArgumentException("duration 必须大于 0");
        }

        String prompt = """
                你是一名专业的城市文旅短视频编剧。

                请为以下旅游目的地生成一份完整的短视频脚本。

                【旅游目的地】
                %s

                【视频主题】
                %s

                【视频时长】
                %d 秒

                【脚本要求】
                1. 使用中文。
                2. 风格适合城市文旅宣传。
                3. 具有较强的画面感。
                4. 突出当地文化、风景、美食或特色体验。
                5. 根据视频时长合理控制旁白数量。
                6. 给出镜头画面建议。
                7. 每个镜头包含镜头编号、画面、旁白和建议时长。
                8. 开头具有吸引力。
                9. 结尾具有传播性。
                10. 方便后续自动生成视频。

                请直接输出完整脚本，不要解释生成过程。
                """.formatted(
                destination,
                theme,
                duration
        );

        return callGemini(prompt);
    }

    public String generateStoryboard(
            String script,
            int sceneCount) {

        if (script == null || script.isBlank()) {
            throw new IllegalArgumentException("script 不能为空");
        }

        if (sceneCount <= 0) {
            throw new IllegalArgumentException(
                    "sceneCount 必须大于 0"
            );
        }

        String prompt = """
                你是一名专业的影视分镜设计师。

                请根据下面的旅游短视频脚本生成详细分镜。

                【原始脚本】
                %s

                【分镜数量】
                %d

                【分镜要求】
                1. 使用中文。
                2. 严格生成 %d 个场景。
                3. 每个场景包含：
                   - sceneNo
                   - title
                   - description
                   - narration
                   - duration
                   - camera
                   - visualPrompt
                4. 场景之间具有自然的叙事逻辑。
                5. visualPrompt 使用英文。
                6. visualPrompt 具体描述人物、环境、建筑、光线、天气、
                   构图、镜头语言和视觉风格。
                7. 尽量避免重复镜头。
                8. 最终结果方便后端解析。

                最后只输出 JSON 数组，
                不要输出 Markdown 代码块，
                不要解释。
                """.formatted(
                script,
                sceneCount,
                sceneCount
        );

        return callGemini(prompt);
    }

    private String callGemini(String prompt) {

        try {
            Map<String, Object> textPart = new HashMap<>();
            textPart.put("text", prompt);

            Map<String, Object> content = new HashMap<>();
            content.put("parts", new Object[]{textPart});

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put(
                    "contents",
                    new Object[]{content}
            );

            String jsonBody =
                    objectMapper.writeValueAsString(requestBody);

            String url =
                    "https://generativelanguage.googleapis.com/v1beta/models/"
                            + model
                            + ":generateContent";

            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .timeout(Duration.ofSeconds(120))
                            .header(
                                    "Content-Type",
                                    "application/json"
                            )
                            .header(
                                    "x-goog-api-key",
                                    apiKey
                            )
                            .POST(
                                    HttpRequest.BodyPublishers
                                            .ofString(jsonBody)
                            )
                            .build();

            HttpResponse<String> response =
                    httpClient().send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            if (response.statusCode() < 200
                    || response.statusCode() >= 300) {

                throw new RuntimeException(
                        "Gemini API 请求失败，HTTP "
                                + response.statusCode()
                                + "："
                                + response.body()
                );
            }

            JsonNode root =
                    objectMapper.readTree(response.body());

            JsonNode candidates =
                    root.path("candidates");

            if (!candidates.isArray()
                    || candidates.isEmpty()) {

                throw new RuntimeException(
                        "Gemini 没有返回 candidates："
                                + response.body()
                );
            }

            JsonNode parts =
                    candidates
                            .get(0)
                            .path("content")
                            .path("parts");

            if (!parts.isArray()
                    || parts.isEmpty()) {

                throw new RuntimeException(
                        "Gemini 没有返回有效内容："
                                + response.body()
                );
            }

            StringBuilder result = new StringBuilder();

            for (JsonNode part : parts) {

                JsonNode text = part.get("text");

                if (text != null
                        && !text.asText().isBlank()) {

                    result.append(text.asText());
                }
            }

            String finalText = result.toString().trim();

            if (finalText.isBlank()) {
                throw new RuntimeException(
                        "Gemini 返回文本为空："
                                + response.body()
                );
            }

            return finalText;

        } catch (IOException e) {

            throw new RuntimeException(
                    "Gemini API JSON 处理失败："
                            + e.getMessage(),
                    e
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new RuntimeException(
                    "Gemini API 请求被中断",
                    e
            );
        }
    }

    private synchronized HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(30))
                    .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", 7897)))
                    .build();
        }
        return httpClient;
    }
}
