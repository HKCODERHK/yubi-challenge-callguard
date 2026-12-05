package com.himanshu.callguard.run;

import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.io.Json;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Verdict;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * A tiny HTTP server using only the JDK (com.sun.net.httpserver), so a reviewer can paste a transcript
 * and see the verdict live.
 *
 *   GET  /            the "Try it" page
 *   POST /api/audit   body = one transcript JSON, response = verdict JSON
 *   GET  /api/health  {"status":"ok"}
 *   GET  /report      the HTML report from the last `make run`, if present
 */
public final class ApiServer {

    private static final int MAX_BODY = 256 * 1024;

    private final HttpServer server;

    public ApiServer(Auditor auditor, int port, Path reportDir) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));

        server.createContext("/api/audit", ex -> {
            try (ex) {
                if (!"POST".equals(ex.getRequestMethod())) {
                    send(ex, 405, "application/json", "{\"error\":\"use POST\"}");
                    return;
                }
                byte[] body = readLimited(ex.getRequestBody());
                if (body == null) {
                    send(ex, 413, "application/json", "{\"error\":\"body larger than 256 KB\"}");
                    return;
                }
                Verdict v = auditor.auditLine(new String(body, StandardCharsets.UTF_8), "api-request");
                send(ex, 200, "application/json", TranscriptCodec.encode(v));
            }
        });

        server.createContext("/api/health", ex -> {
            try (ex) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("status", "ok");
                m.put("policyVersion", auditor.policy().version());
                send(ex, 200, "application/json", Json.write(m));
            }
        });

        server.createContext("/report", ex -> {
            try (ex) {
                Path f = reportDir.resolve("report.html");
                if (Files.exists(f)) send(ex, 200, "text/html; charset=utf-8", Files.readString(f));
                else send(ex, 404, "text/plain", "No report yet. Run: make run");
            }
        });

        server.createContext("/", ex -> {
            try (ex) {
                if (!"/".equals(ex.getRequestURI().getPath())) {
                    send(ex, 404, "text/plain", "not found");
                    return;
                }
                try (InputStream in = ApiServer.class.getResourceAsStream("/web/index.html")) {
                    send(ex, 200, "text/html; charset=utf-8", new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        });
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] b = in.readNBytes(MAX_BODY + 1);
        return b.length > MAX_BODY ? null : b;
    }

    private static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
