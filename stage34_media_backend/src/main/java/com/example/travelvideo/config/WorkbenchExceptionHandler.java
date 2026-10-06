package com.example.travelvideo.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.util.DisconnectedClientHelper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一工作台错误响应，前端可直接展示 message。
 */
@RestControllerAdvice
@Slf4j
public class WorkbenchExceptionHandler {
    private static final DisconnectedClientHelper DISCONNECTED_CLIENT =
            new DisconnectedClientHelper(WorkbenchExceptionHandler.class.getName());
    private static final List<String> MEDIA_HEADERS = List.of(
            HttpHeaders.CONTENT_LENGTH, HttpHeaders.CONTENT_DISPOSITION, HttpHeaders.CONTENT_RANGE,
            HttpHeaders.ACCEPT_RANGES, HttpHeaders.CONTENT_ENCODING, HttpHeaders.ETAG, HttpHeaders.LAST_MODIFIED,
            HttpHeaders.CONTENT_TYPE, HttpHeaders.CACHE_CONTROL);

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException e,
            HttpServletRequest request, HttpServletResponse response) {
        return error(e, HttpStatus.BAD_REQUEST, request, response);
    }

    @ExceptionHandler(com.example.travelvideo.provider.Stage2NarrationBudgetException.class)
    public ResponseEntity<Map<String, Object>> handleNarrationBudget(
            com.example.travelvideo.provider.Stage2NarrationBudgetException e,
            HttpServletRequest request, HttpServletResponse response) {
        return error(e, HttpStatus.UNPROCESSABLE_ENTITY, request, response);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> handleRuntime(RuntimeException e,
            HttpServletRequest request, HttpServletResponse response) {
        return error(e, HttpStatus.INTERNAL_SERVER_ERROR, request, response);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception e,
            HttpServletRequest request, HttpServletResponse response) {
        return error(e, HttpStatus.INTERNAL_SERVER_ERROR, request, response);
    }

    private ResponseEntity<Map<String, Object>> error(Exception e, HttpStatus fallbackStatus,
            HttpServletRequest request, HttpServletResponse response) {
        // 关闭播放器、取消 Range 请求等情况下连接已经不可写，不能再追加 JSON。
        if (DISCONNECTED_CLIENT.checkAndLogClientDisconnectedException(e)) return null;
        if (response.isCommitted()) {
            log.warn("响应已发送，停止写入错误信息: {} {}", request.getMethod(), request.getRequestURI(), e);
            return null;
        }

        // 保留 CORS、Cookie 等通用头，只丢弃尚未发送的媒体数据与媒体专用头。
        Map<String, List<String>> preservedHeaders = new LinkedHashMap<>();
        for (String header : response.getHeaderNames()) {
            if (MEDIA_HEADERS.stream().noneMatch(media -> media.equalsIgnoreCase(header))) {
                preservedHeaders.put(header, List.copyOf(response.getHeaders(header)));
            }
        }
        // reset 同时清除容器保存的 Content-Length、编码和输出流状态；仅删头/缓冲区不够。
        response.reset();
        preservedHeaders.forEach((header, values) -> values.forEach(value -> response.addHeader(header, value)));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");

        // 404、405 等框架异常保留其状态码及 Allow 等响应头。
        ErrorResponse frameworkError = e instanceof ErrorResponse error ? error : null;
        HttpStatusCode status = frameworkError == null ? fallbackStatus : frameworkError.getStatusCode();
        if (status.is5xxServerError()) {
            log.error("请求处理失败: {} {}", request.getMethod(), request.getRequestURI(), e);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("code", status.value());
        body.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        body.put("error", e.getClass().getSimpleName());
        if (e instanceof com.example.travelvideo.provider.Stage2NarrationBudgetException budget) {
            body.put("errorCode", "NARRATION_TIMING_BUDGET");
            body.put("issues", budget.getIssues());
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        if (frameworkError != null) builder.headers(frameworkError.getHeaders());
        return builder.contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(body);
    }
}
