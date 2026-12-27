package com.devterse.terselog.api.auth.controller;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 가짜 구글·GitHub. 토큰 요청의 코드(한 번만 사용), client 키, redirect_uri, PKCE를 실제 제공자처럼 확인한다.
 * 사용자가 로그인 화면에서 승인하는 일은 {@link #approve}로 흉내 낸다.
 */
class FakeOAuthServer {

    static final String CLIENT_ID = "fake-id";
    static final String CLIENT_SECRET = "fake-secret";

    private record Grant(String challenge, String redirectUri, String userJson, String emailsJson) {
    }

    private final Map<String, Grant> codes = new ConcurrentHashMap<>();
    private final Map<String, Grant> tokens = new ConcurrentHashMap<>();
    private final HttpServer server;
    volatile boolean broken;   // true면 모든 응답이 500

    FakeOAuthServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/google/token", exchange -> token(exchange, 400, "invalid_grant"));
        server.createContext("/github/token", exchange -> token(exchange, 200, "bad_verification_code"));   // GitHub는 오류도 200이다
        server.createContext("/user", exchange -> resource(exchange, false));
        server.createContext("/emails", exchange -> resource(exchange, true));
        server.start();
    }

    String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    void stop() {
        server.stop(0);
    }

    /** 사용자가 승인했다. 우리 서버가 만든 주소의 값으로 코드를 발급한다 */
    String approve(Map<String, String> authorizeParams, String userJson, String emailsJson) {
        String code = UUID.randomUUID().toString();
        codes.put(code, new Grant(authorizeParams.get("code_challenge"), authorizeParams.get("redirect_uri"), userJson, emailsJson));
        return code;
    }

    private void token(HttpExchange exchange, int errorStatus, String codeError) throws IOException {
        Map<String, String> form = parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        if (!CLIENT_ID.equals(form.get("client_id")) || !CLIENT_SECRET.equals(form.get("client_secret"))) {
            respond(exchange, errorStatus, "{\"error\":\"invalid_client\"}");
            return;
        }
        Grant grant = codes.remove(form.getOrDefault("code", ""));
        if (grant == null || !grant.redirectUri().equals(form.get("redirect_uri"))
                || !grant.challenge().equals(s256(form.getOrDefault("code_verifier", "")))) {
            respond(exchange, errorStatus, "{\"error\":\"" + codeError + "\"}");
            return;
        }
        String accessToken = UUID.randomUUID().toString();
        tokens.put(accessToken, grant);
        respond(exchange, 200, "{\"access_token\":\"" + accessToken + "\",\"token_type\":\"Bearer\",\"scope\":\"x\"}");
    }

    private void resource(HttpExchange exchange, boolean emails) throws IOException {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        Grant grant = header == null ? null : tokens.get(header.replace("Bearer ", ""));
        if (grant == null) {
            respond(exchange, 401, "{}");
            return;
        }
        respond(exchange, 200, emails ? grant.emailsJson() : grant.userJson());
    }

    private void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(broken ? 500 : status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    static Map<String, String> parse(String query) {
        Map<String, String> result = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            result.put(parts[0], URLDecoder.decode(parts.length > 1 ? parts[1] : "", StandardCharsets.UTF_8));
        }
        return result;
    }

    private static String s256(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
