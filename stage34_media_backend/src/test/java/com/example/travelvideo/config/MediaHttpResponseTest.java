package com.example.travelvideo.config;

import com.example.travelvideo.controller.WorkbenchController;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 真实 MVC 静态资源和下载响应；使用临时文件与内存仓库，不启动运行数据库。 */
class MediaHttpResponseTest {
    @TempDir Path root;
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private final byte[] movie = new byte[1024];

    @BeforeEach
    void setUp() throws Exception {
        for (int i = 0; i < movie.length; i++) movie[i] = (byte) i;
        Path path = root.resolve("movie.mp4"); Files.write(path, movie);
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
                "file.storage.base-dir", root.toString(), "workbench.rag-assets-dir", root.resolve("rag/img").toString())));
        context.register(MvcFixture.class, WebConfig.class, WorkbenchExceptionHandler.class);
        context.refresh();
        Project project = new Project(); project.setId(123L); project.setResultVideoPath(path.toString());
        when(context.getBean(ProjectRepository.class).findById(123L)).thenReturn(Optional.of(project));
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach void closeContext() { if (context != null) context.close(); }

    @Test
    void replacesUnsentVideoWithJsonErrorAndRemovesStaleMediaHeaders() throws Exception {
        var result = mvc.perform(get("/fixture/video-error").accept("video/mp4"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("fixture file read error"))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_RANGE))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_ENCODING))
                .andExpect(header().doesNotExist(HttpHeaders.ACCEPT_RANGES))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(header().doesNotExist(HttpHeaders.LAST_MODIFIED))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andReturn();
        assertNotEquals("99999", result.getResponse().getHeader(HttpHeaders.CONTENT_LENGTH));
        assertTrue(result.getResponse().getContentAsString().startsWith("{"), "缓冲的视频字节必须清除");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/fixture/disconnected", "/fixture/wrapped-disconnect"})
    void disconnectedResponseDoesNotWriteJson(String url) throws Exception {
        mvc.perform(get(url).accept("video/mp4"))
                .andExpect(content().bytes(new byte[0]))
                .andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL));
    }

    @Test
    void committedResponseRetainsSentVideoAndDoesNotAppendJson() throws Exception {
        mvc.perform(get("/fixture/committed").accept("video/mp4"))
                .andExpect(content().bytes(new byte[]{1, 2, 3}))
                .andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL));
    }

    @Test
    void upstreamFailureIsStillReportedInsteadOfBeingTreatedAsBrowserDisconnect() throws Exception {
        mvc.perform(get("/fixture/upstream-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("RestClientException"));
    }

    @Test
    void normalBadRequestKeepsExistingJsonContract() throws Exception {
        mvc.perform(get("/fixture/bad-request"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("invalid input"));
    }

    @Test
    void missingResourceAndUnsupportedMethodKeepFrameworkStatuses() throws Exception {
        mvc.perform(get("/data/missing.mp4"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(404));
        mvc.perform(post("/fixture/bad-request"))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value(405))
                .andExpect(header().exists(HttpHeaders.ALLOW));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/data/movie.mp4", "/api/workbench/projects/123/video/download"})
    void fullVideoAndHeadResponsesRemainUsable(String url) throws Exception {
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("video/mp4"))
                .andExpect(content().bytes(movie));
        // MockMvc 的下载控制器不经过 Servlet 容器的 HEAD 正文抑制，仅检查状态与头。
        mvc.perform(head(url)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "1024"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/data/movie.mp4", "/api/workbench/projects/123/video/download"})
    void rangeAndSuffixRequestsReturnCorrectBytes(String url) throws Exception {
        mvc.perform(get(url).header(HttpHeaders.RANGE, "bytes=10-19"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 10-19/1024"))
                .andExpect(content().bytes(Arrays.copyOfRange(movie, 10, 20)));
        mvc.perform(get(url).header(HttpHeaders.RANGE, "bytes=-10"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes(Arrays.copyOfRange(movie, 1014, 1024)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/data/movie.mp4", "/api/workbench/projects/123/video/download"})
    void invalidRangeKeeps416WithoutJsonConverterFailure(String url) throws Exception {
        for (String range : new String[]{"bytes=9999-", "bytes=broken"}) {
            mvc.perform(get(url).header(HttpHeaders.RANGE, range))
                    .andExpect(status().isRequestedRangeNotSatisfiable())
                    .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */1024"))
                    .andExpect(result -> assertNotEquals(MediaType.APPLICATION_JSON_VALUE,
                            result.getResponse().getContentType()));
        }
    }

    @Configuration
    @EnableWebMvc
    static class MvcFixture {
        @Bean ProjectRepository projects() { return mock(ProjectRepository.class); }
        @Bean JobRepository jobs() { return mock(JobRepository.class); }
        @Bean WorkbenchController workbenchController(ProjectRepository projects, JobRepository jobs) {
            return new WorkbenchController(projects, jobs, null, null, null, null, null, null, null, null, null, null, null, null);
        }
        @Bean ErrorFixture errors() { return new ErrorFixture(); }
    }

    @RestController
    static class ErrorFixture {
        @GetMapping(value = "/fixture/video-error", produces = "video/mp4")
        void videoError(HttpServletResponse response) throws IOException {
            response.setContentType("video/mp4"); response.setStatus(206);
            response.setHeader(HttpHeaders.CONTENT_LENGTH, "99999");
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes 0-99998/99999");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=movie.mp4");
            response.setHeader(HttpHeaders.CONTENT_ENCODING, "gzip");
            response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
            response.setHeader(HttpHeaders.ETAG, "old-video");
            response.setHeader(HttpHeaders.LAST_MODIFIED, "Wed, 01 Oct 2025 00:00:00 GMT");
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173");
            response.getOutputStream().write(new byte[]{1, 2, 3});
            throw new IOException("fixture file read error");
        }

        @GetMapping("/fixture/disconnected")
        void disconnected(HttpServletResponse response) throws IOException {
            response.setContentType("video/mp4");
            throw new AsyncRequestNotUsableException("ServletOutputStream failed to write",
                    new IOException("Connection reset by peer"));
        }

        @GetMapping("/fixture/wrapped-disconnect")
        void wrappedDisconnect(HttpServletResponse response) {
            response.setContentType("video/mp4");
            throw new RuntimeException("write failed", new IOException("Broken pipe"));
        }

        @GetMapping("/fixture/committed")
        void committed(HttpServletResponse response) throws IOException {
            response.setContentType("video/mp4"); response.getOutputStream().write(new byte[]{1, 2, 3});
            response.flushBuffer(); throw new IOException("fixture file read error after commit");
        }

        @GetMapping("/fixture/upstream-error")
        void upstreamError() { throw new RestClientException("upstream failed", new IOException("Broken pipe")); }

        @GetMapping("/fixture/bad-request")
        void badRequest() { throw new IllegalArgumentException("invalid input"); }
    }
}
