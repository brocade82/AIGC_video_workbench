package com.example.travelvideo.provider;

import com.example.travelvideo.config.WenlvApiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;

/** 拦截实际客户端的 HTTP 请求，验证序列化内容；不会建立网络连接。 */
class WenlvAspectRatioContractTest {
    @Test void sendsSavedPlanningAndExactCopywritingAndReadsGenerationModeAcknowledgement() throws Exception {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        var server = MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate")).build();
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andExpect(jsonPath("$.generation_mode").value("storyboard"))
                .andExpect(jsonPath("$.content_plan_override.core_angle").value("用户保存的创意"))
                .andExpect(jsonPath("$.copywriting_override").value("保留原文/shot/分镜正文"))
                .andExpect(jsonPath("$.title_override").value("用户片名"))
                .andRespond(withSuccess("{\"title\":\"用户片名\",\"generation_mode\":\"storyboard\",\"storyboard\":[]}", MediaType.APPLICATION_JSON));
        var plan = new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"core_angle\":\"用户保存的创意\"}");
        var response = provider.generateFullStoryboard("杭州", "西湖", "综合", "游客", "唯美抒情", "30s", "原始要求", "16:9", "zh", plan, "保留原文/shot/分镜正文", "用户片名", "storyboard");
        assertEquals("storyboard", response.getGenerationMode());
        server.verify();
    }
    @Test void retainsPlanningAndTheUnmappedWireResponseBeforeDtoConversion() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        var server = MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate")).build();
        String wire = "{\"title\":\"西湖\",\"content_plan\":{\"core_angle\":\"慢游\"},\"storyboard\":[],\"unknown_future_metadata\":{\"keep\":true}}";
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andRespond(withSuccess(wire, MediaType.APPLICATION_JSON));
        var response = provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", "黄昏逆光");
        assertEquals("慢游", response.getContentPlan().path("core_angle").asText());
        assertEquals(wire, response.getRawResponseJson());
        server.verify();
    }
    @Test void sendsActualVoiceLanguageAndTargetAndRetainsStructuredBudgetDiagnostics() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        var client = (RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate");
        var server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andExpect(jsonPath("$.voice_language").value("en"))
                .andExpect(jsonPath("$.target_duration_seconds").value(45))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":{\"code\":\"NARRATION_TIMING_BUDGET\",\"message\":\"第 2 个分镜（英文）预计朗读 8 秒，可用 2.5 秒\",\"issues\":[{\"sceneNo\":2,\"language\":\"en\",\"reason\":\"too_long\"}]}}"));
        var error = assertThrows(Stage2NarrationBudgetException.class,
                () -> provider.generateFullStoryboard("杭州", "西湖", "综合", "游客", "科技感", "45s", "", "9:16", "en"));
        assertTrue(error.getMessage().contains("第 2 个分镜（英文）"));
        assertEquals(1, error.getIssues().size());
        server.verify();
    }
    @Test void recognizesModelAuthenticationFailureWrappedByStageTwoAsHttp500() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        var client = (RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate");
        var server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"生成失败：Error code: 401 - authentication_error: API key sk-unit-test-secret is invalid\"}"));
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", ""));
        assertTrue(error.getMessage().contains("文案模型认证失败（401）"));
        assertTrue(error.getMessage().contains("LLM_API_KEY"));
        assertTrue(error.getMessage().contains("完整重启阶段二"));
        assertFalse(error.getMessage().contains("sk-unit-test-secret"));
        server.verify();
    }

    @Test void directUnauthorizedAndUnrelatedServerErrorsRemainDistinct() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        var client = (RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate");
        var server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("invalid credentials"));
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"分镜 4 的双语字幕补齐失败\"}"));
        var unauthorized = assertThrows(RuntimeException.class,
                () -> provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", ""));
        assertTrue(unauthorized.getMessage().contains("认证失败（401）"));
        var other = assertThrows(RuntimeException.class,
                () -> provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", ""));
        assertTrue(other.getMessage().contains("分镜 4 的双语字幕补齐失败"));
        assertFalse(other.getMessage().contains("认证失败"));
        server.verify();
    }
    @Test void adaptsNewDurationWithoutLosingTheActualTargetOrUserText() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        RestTemplate client = (RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate");
        var server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andExpect(jsonPath("$.duration").value("60s"))
                .andExpect(jsonPath("$.custom_materials").value(containsString("保留用户说明")))
                .andExpect(jsonPath("$.custom_materials").value(containsString("45 秒")))
                .andRespond(withSuccess("{\"title\":\"Fixture\",\"storyboard\":[]}", MediaType.APPLICATION_JSON));
        provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "45s", "保留用户说明");
        server.verify();
    }
    @Test void sendsOptionalRatioAndKeepsTheExistingUserText() {
        var config = new WenlvApiProperties();
        config.setBaseUrl("http://stage2.invalid");
        var provider = new WenlvAIProvider(config);
        RestTemplate client = (RestTemplate) ReflectionTestUtils.getField(provider, "restTemplate");
        var server = MockRestServiceServer.bindTo(client).build();
        String response = "{\"title\":\"Fixture\",\"storyboard\":[]}";
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andExpect(jsonPath("$.aspect_ratio").value("9:16"))
                .andExpect(jsonPath("$.custom_materials").value("保留用户说明"))
                .andExpect(jsonPath("$.duration").value("30s"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://stage2.invalid/api/generate"))
                .andExpect(jsonPath("$.aspect_ratio").value("16:9"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", "保留用户说明", "9:16");
        provider.generateFullStoryboard("杭州", "西湖", "自然风光", "游客", "唯美抒情", "30s", "");
        server.verify();
    }
}
