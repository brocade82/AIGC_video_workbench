package com.example.travelvideo.service;

import com.example.travelvideo.config.*;
import com.example.travelvideo.controller.WorkbenchImageController;
import com.example.travelvideo.entity.*;
import com.example.travelvideo.provider.*;
import com.example.travelvideo.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class QwenImageApiTest {
    @TempDir Path temp;
    MockMvc api;
    ImageGenerationInputService inputs;
    ImageGenerationJobRepository jobs;
    ImageGenerationItemRepository items;
    ImageGenerationRunner runner;
    ImageGenerationJob saved;
    final ObjectMapper json = new ObjectMapper();
    @BeforeEach void setup() {
        var config = new ImageModuleProperties(); config.setEnabled(true); config.setBaseUrl("http://127.0.0.1:1");
        inputs = new ImageGenerationInputService(temp.toString()); jobs = mock(ImageGenerationJobRepository.class);
        items = mock(ImageGenerationItemRepository.class); runner = mock(ImageGenerationRunner.class);
        when(jobs.findAll()).thenReturn(List.of());
        when(jobs.saveAndFlush(any())).thenAnswer(call -> { saved = call.getArgument(0); saved.setId(99L); return saved; });
        when(jobs.findById(99L)).thenAnswer(call -> Optional.ofNullable(saved));
        when(items.findByJobIdOrderByImageNo(99L)).thenReturn(List.of());
        var tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any(TransactionDefinition.class))).thenAnswer(call -> mock(TransactionStatus.class));
        var provider = new QwenImageProvider(config, new DefaultResourceLoader());
        var controller = new WorkbenchImageController(jobs, items, mock(AssetRepository.class), List.of(provider), runner,
                config, new SafetyService(), tx, inputs);
        api = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new WorkbenchExceptionHandler()).build();
    }
    MockMultipartFile file(int width, int height) throws Exception {
        var bytes = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("file", "参考图.png", "image/png", bytes.toByteArray());
    }
    String upload(int width, int height) throws Exception {
        var response = api.perform(multipart("/api/workbench/image-jobs/inputs").file(file(width, height)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("id").asText();
    }
    Map<String, Object> body() {
        return new LinkedHashMap<>(Map.of("provider", "comfyui-qwen-image", "prompt", "将建筑改成夜景", "negativePrompt", "模糊",
                "width", 128, "height", 96, "count", 2, "seed", 42, "mode", "image-to-image"));
    }
    @Test void uploadAndApiPersistOrderedImagesMaskAndAllPageSettings() throws Exception {
        String first = upload(100, 80), second = upload(60, 80), mask = upload(100, 80);
        assertTrue(java.nio.file.Files.isRegularFile(inputs.resolve(first)));
        var body = body(); body.put("referenceImageIds", List.of(first, second)); body.put("maskImageId", mask);
        body.putAll(Map.of("steps", 12, "cfg", 1.5, "denoise", 0.8, "sampler", "euler", "scheduler", "simple",
                "fitMode", "裁剪", "refImageSize", "768", "optimizePrompt", false, "optimizerLanguage", "English"));
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk());
        assertEquals("image-to-image", saved.getMode()); assertEquals(first + "," + second, saved.getReferenceImageIds());
        assertEquals(mask, saved.getMaskImageId()); assertEquals(12, saved.getSteps()); assertEquals(1.5, saved.getCfg());
        assertEquals(0.8, saved.getDenoise()); assertEquals("euler", saved.getSampler()); assertEquals("simple", saved.getScheduler());
        assertEquals("裁剪", saved.getFitMode()); assertEquals("768", saved.getRefImageSize());
        assertFalse(saved.getOptimizePrompt()); assertEquals("English", saved.getOptimizerLanguage());
        verify(items, times(2)).saveAndFlush(any()); verify(runner).run(99L);
    }
    @Test void rejectsMissingImageUnsafeIdsWrongMaskDimensionsAndUnsupportedSamplerBeforeQueueing() throws Exception {
        var body = body();
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.put("referenceImageIds", List.of("../../secret"));
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.put("referenceImageIds", List.of(upload(100, 80))); body.put("maskImageId", upload(80, 100));
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        body.remove("maskImageId"); body.put("sampler", "unsupported");
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isBadRequest());
        verify(jobs, never()).saveAndFlush(any()); verifyNoInteractions(runner);
    }
    @Test void textToImageWorksWithoutUploadsAndRejectsUndecodableFile() throws Exception {
        var body = body(); body.put("mode", "text-to-image");
        api.perform(post("/api/workbench/image-jobs").contentType("application/json").content(json.writeValueAsString(body))).andExpect(status().isOk());
        assertEquals("text-to-image", saved.getMode()); assertEquals("", saved.getReferenceImageIds()); assertNull(saved.getMaskImageId());
        api.perform(multipart("/api/workbench/image-jobs/inputs").file(new MockMultipartFile("file", "bad.png", "image/png", new byte[]{1,2,3})))
                .andExpect(status().isBadRequest());
        var response = api.perform(get("/api/workbench/image-jobs/options")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(response.contains("image-to-image")); assertTrue(response.contains("maxReferenceImages"));
    }
}
