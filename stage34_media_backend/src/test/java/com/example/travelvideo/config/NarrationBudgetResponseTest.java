package com.example.travelvideo.config;

import com.example.travelvideo.provider.Stage2NarrationBudgetException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NarrationBudgetResponseTest {
    @Test void budgetErrorsRetainStructuredDetailsAndUse422() {
        var issues = List.of(Map.of("sceneNo", 2, "language", "en", "estimatedSpeechSeconds", 8));
        var response = new WorkbenchExceptionHandler().handleNarrationBudget(
                new Stage2NarrationBudgetException("第 2 个分镜（英文）预计朗读 8 秒，可用 2.5 秒", issues, null),
                new MockHttpServletRequest("POST", "/api/workbench/projects"), new MockHttpServletResponse());
        assertNotNull(response); assertEquals(422, response.getStatusCode().value());
        assertEquals("NARRATION_TIMING_BUDGET", response.getBody().get("errorCode"));
        assertEquals(issues, response.getBody().get("issues"));
        assertTrue(response.getBody().get("message").toString().contains("第 2 个分镜（英文）"));
    }
}
