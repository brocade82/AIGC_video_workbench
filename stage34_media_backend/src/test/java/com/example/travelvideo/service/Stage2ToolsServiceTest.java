package com.example.travelvideo.service;

import com.example.travelvideo.config.WenlvApiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import java.util.List;
import java.util.Map;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class Stage2ToolsServiceTest {
    private Stage2ToolsService service() {
        var config = new WenlvApiProperties(); config.setBaseUrl("http://stage2.invalid/");
        return new Stage2ToolsService(config);
    }
    private MockRestServiceServer server(Stage2ToolsService service) {
        return MockRestServiceServer.bindTo((RestTemplate) ReflectionTestUtils.getField(service, "client")).build();
    }
    @Test void uploadsRealMultipartAndReadsPersistedMaterials() throws Exception {
        var service = service(); var server = server(service);
        server.expect(requestTo("http://stage2.invalid/api/upload-materials"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Content-Type", containsString("multipart/form-data;boundary=")))
                .andExpect(content().string(containsString("name=\"files\"")))
                .andExpect(content().string(containsString("fixture reference")))
                .andRespond(withSuccess("{\"code\":0,\"data\":[{\"filename\":\"reference.txt\",\"kind\":\"text\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://stage2.invalid/api/materials"))
                .andRespond(withSuccess("{\"code\":0,\"data\":[{\"filename\":\"reference.txt\"}]}", MediaType.APPLICATION_JSON));
        assertEquals(0, service.upload(List.of(new MockMultipartFile("files", "reference.txt", "text/plain", "fixture reference".getBytes()))).get("code"));
        assertEquals(1, ((List<?>) service.materials().get("data")).size()); server.verify();
    }
    @Test void searchPreservesChineseQuery() {
        var service = service(); var server = server(service);
        server.expect(requestTo("http://stage2.invalid/api/search"))
                .andExpect(jsonPath("$.query").value("龙泉青瓷"))
                .andRespond(withSuccess("{\"code\":0,\"data\":[]}", MediaType.APPLICATION_JSON));
        assertEquals(0, service.search(Map.of("query", "龙泉青瓷")).get("code")); server.verify();
    }
    @Test void deletingMaterialEncodesFilenameAndPropagatesValidationErrors() {
        var service = service(); var server = server(service);
        server.expect(requestTo("http://stage2.invalid/api/materials/text/%E5%93%81%E7%89%8C%20%E8%B5%84%E6%96%99.txt"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess("{\"code\":0}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://stage2.invalid/api/search"))
                .andRespond(withBadRequest().body("{\"detail\":\"检索词无效\"}"));
        service.deleteMaterial("text", "品牌 资料.txt");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.search(Map.of())).getMessage().contains("检索词无效"));
        server.verify();
    }
}
