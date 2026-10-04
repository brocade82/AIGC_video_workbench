package com.example.travelvideo.provider;

import com.example.travelvideo.config.WenlvApiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.hamcrest.Matchers.containsString;

/** 拦截实际客户端的 HTTP 请求，验证序列化内容；不会建立网络连接。 */
class WenlvAspectRatioContractTest {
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
