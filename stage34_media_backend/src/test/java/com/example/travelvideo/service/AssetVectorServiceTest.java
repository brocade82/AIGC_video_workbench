package com.example.travelvideo.service;

import com.example.travelvideo.config.AssetVectorProperties;
import com.example.travelvideo.entity.Asset;
import com.example.travelvideo.repository.AssetRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.travelvideo.LocalHttpFixture;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssetVectorServiceTest {
    @TempDir Path temp;
    private LocalHttpFixture server;
    private AssetVectorProperties config;
    private AssetVectorService vectors;
    private AssetCatalogService catalog;
    private Asset asset;
    private final AtomicInteger requests = new AtomicInteger();
    private Map<String, Object> item(String id, String origin, String text) {
        return Map.of("id", id, "imageOrigin", origin, "description", text, "available", true, "name", id + ".png");
    }
    @BeforeEach void prepare() throws Exception {
        server = new LocalHttpFixture();
        server.createContext("/embeddings", exchange -> {
            requests.incrementAndGet(); String input = new ObjectMapper().readTree(exchange.getRequestBody()).path("input").asText();
            String value = input.contains("无效") ? "[0,0]" : input.contains("海") ? "[1,0]" : "[0,1]";
            byte[] bytes = ("{\"data\":[{\"embedding\":" + value + "}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        }); server.start();
        config = new AssetVectorProperties(); config.setEnabled(true); config.setModel("fixture-v1");
        config.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/embeddings");
        catalog = mock(AssetCatalogService.class); var assets = mock(AssetRepository.class);
        asset = new Asset(); asset.setId(1L); asset.setType("image");
        when(assets.findById(1L)).thenReturn(Optional.of(asset));
        vectors = new AssetVectorService(config, catalog, assets, temp.toString());
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void separatesIndexesScopesSearchAndInvalidatesOldModel() throws Exception {
        var real = item("rag:scenic/sea.png", "REAL", "海岸实拍");
        var ai = item("1", "AI", "山峰 AI");
        when(catalog.allImages(null)).thenReturn(List.of(real, ai));
        vectors.index(real); vectors.index(ai); vectors.index(ai);
        assertEquals(2, requests.get()); assertEquals("INDEXED", asset.getIndexStatus());
        try (var files = Files.list(temp.resolve("asset-vectors/real"))) { assertEquals(1, files.count()); }
        try (var files = Files.list(temp.resolve("asset-vectors/ai"))) { assertEquals(1, files.count()); }
        assertEquals("rag:scenic/sea.png", vectors.search("海", "REAL", 40).get(0).get("id"));
        assertEquals(List.of("1"), vectors.search("海", "AI", 40).stream().map(i -> i.get("id")).toList());
        assertEquals("rag:scenic/sea.png", vectors.search("海", "ALL", 40).get(0).get("id"));
        config.setModel("fixture-v2");
        assertTrue(vectors.search("海", "ALL", 40).isEmpty()); assertFalse(vectors.indexed(ai));
        vectors.index(ai); assertTrue(vectors.indexed(ai));
        vectors.remove("1"); assertFalse(vectors.indexed(ai));
    }
    @Test void refusesDisabledUnknownAndInvalidVectorsWithoutLosingImage() throws Exception {
        Path image = Files.writeString(temp.resolve("saved-image.png"), "image");
        config.setEnabled(false);
        assertThrows(IllegalArgumentException.class, () -> vectors.index(item("1", "AI", "海")));
        assertEquals(0, requests.get()); assertEquals("PENDING", asset.getIndexStatus());
        config.setEnabled(true);
        assertThrows(IllegalArgumentException.class, () -> vectors.index(item("1", "UNKNOWN", "海")));
        assertEquals(0, requests.get());
        assertThrows(java.io.IOException.class, () -> vectors.index(item("1", "AI", "无效")));
        assertEquals("FAILED", asset.getIndexStatus()); assertTrue(Files.exists(image));
        assertFalse(Files.exists(temp.resolve("asset-vectors/ai")));
    }
}
