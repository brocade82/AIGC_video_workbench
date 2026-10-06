package com.example.travelvideo;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 本机阻塞式 HTTP 测试服务器，避免 Windows JDK 的 Unix socket Selector 限制。 */
public final class LocalHttpFixture {
    @FunctionalInterface public interface Handler { void handle(Exchange exchange) throws IOException; }
    private final ServerSocket server;
    private final Map<String, Handler> handlers = new HashMap<>();
    private Thread acceptThread;
    public LocalHttpFixture() throws IOException {
        server = new ServerSocket(); server.bind(new InetSocketAddress("127.0.0.1", 0));
    }
    public InetSocketAddress getAddress() { return (InetSocketAddress) server.getLocalSocketAddress(); }
    public void createContext(String prefix, Handler handler) { handlers.put(prefix, handler); }
    public void start() {
        acceptThread = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket client = server.accept();
                    Thread worker = new Thread(() -> serve(client), "http-fixture-request"); worker.setDaemon(true); worker.start();
                } catch (IOException ignored) { break; }
            }
        }, "http-fixture-accept");
        acceptThread.setDaemon(true); acceptThread.start();
    }
    private void serve(Socket client) {
        try (client) {
            client.setSoTimeout(5000); InputStream input = client.getInputStream();
            ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
            String headers;
            while (true) {
                int next = input.read(); if (next < 0) return;
                headerBytes.write(next);
                if (headerBytes.size() > 32000) throw new IOException("Headers too large");
                if (next == '\n') {
                    headers = headerBytes.toString(StandardCharsets.ISO_8859_1);
                    if (headers.endsWith("\r\n\r\n")) break;
                }
            }
            String[] lines = headers.split("\r\n"); int size = 0;
            Map<String, String> requestHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 1; i < lines.length; i++) {
                int separator = lines[i].indexOf(':');
                if (separator > 0) requestHeaders.put(lines[i].substring(0, separator).trim(),
                        lines[i].substring(separator + 1).trim());
            }
            for (String line : lines) if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) size = Integer.parseInt(line.substring(15).trim());
            if (size > 2 * 1024 * 1024) throw new IOException("Request too large");
            String uri = lines[0].split(" ")[1];
            var handler = handlers.entrySet().stream().filter(entry -> uri.startsWith(entry.getKey()))
                    .max(Comparator.comparingInt(entry -> entry.getKey().length())).orElseThrow().getValue();
            handler.handle(new Exchange(client, input.readNBytes(size), requestHeaders));
        } catch (Exception ignored) { /* 客户端测试会报告连接或响应异常。 */ }
    }
    public void stop(int ignoredDelay) {
        try { server.close(); if (acceptThread != null) acceptThread.join(1000); }
        catch (IOException ignored) {} catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    public static final class Exchange {
        private final Socket client;
        private final byte[] body;
        private final Map<String, String> requestHeaders;
        Exchange(Socket client, byte[] body, Map<String, String> requestHeaders) {
            this.client = client; this.body = body; this.requestHeaders = requestHeaders;
        }
        public String getRequestHeader(String name) { return requestHeaders.get(name); }
        public InputStream getRequestBody() { return new ByteArrayInputStream(body); }
        public void sendResponseHeaders(int status, long size) throws IOException {
            client.getOutputStream().write(("HTTP/1.1 " + status + " OK\r\nContent-Length: " + size + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        }
        public OutputStream getResponseBody() throws IOException { return client.getOutputStream(); }
        public void close() throws IOException { client.close(); }
    }
}
