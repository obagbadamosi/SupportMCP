/*
 * Copyright 2026 Dekaxi Solutions
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.spt.mcp.oauth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.spt.mcp.config.AppProperties;
import org.spt.mcp.model.dto.ZendeskTokens;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class ZendeskOAuthFlow {

    private static final Logger logger = LoggerFactory.getLogger(ZendeskOAuthFlow.class);
    private static final int CALLBACK_TIMEOUT_SECONDS = 60;

    private final AppProperties appProperties;
    private final ZendeskTokenStore tokenStore;
    private final HttpClient httpClient;
    private final AtomicBoolean authInProgress = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public ZendeskOAuthFlow(AppProperties appProperties, ZendeskTokenStore tokenStore) {
        this.appProperties = appProperties;
        this.tokenStore = tokenStore;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    /**
     * Start the OAuth loopback flow non-blocking.
     * Opens the browser, starts a background task to handle the callback, and returns immediately.
     *
     * @return a user-visible message to show in Claude's chat
     */
    public String startFlow() {
        if (!authInProgress.compareAndSet(false, true)) {
            return "Zendesk authentication is already in progress. Please complete sign-in in the browser window that opened, then call this tool again.";
        }

        AppProperties.ZendeskConfig config = appProperties.getZendesk();
        AppProperties.OAuthConfig oauthConfig = config.getOauth();

        String state = generateRandom();
        String codeVerifier = generateRandom();
        String codeChallenge = computeCodeChallenge(codeVerifier);
        int port = oauthConfig.getRedirectPort();
        String redirectUri = "http://localhost:" + port + "/callback";
        String authUrl = buildAuthUrl(config, redirectUri, codeChallenge, state);

        HttpServer server;
        try {
            server = startCallbackServer(port, state, codeVerifier, redirectUri, config);
        } catch (IOException e) {
            authInProgress.set(false);
            logger.error("Failed to start OAuth callback server on port {}", port, e);
            return "Zendesk authentication failed: cannot start callback server on port " + port
                    + ". Check that the port is not in use, or change redirect-port in config.";
        }

        openBrowser(authUrl);

        return "Zendesk authentication required. A browser window has opened — please sign in to Zendesk. "
                + "Once done, call this tool again. If no browser opened, visit: " + authUrl;
    }

    /**
     * Refresh an existing access token using a refresh token.
     */
    public ZendeskTokens refreshToken(String refreshToken) throws IOException, InterruptedException {
        AppProperties.ZendeskConfig config = appProperties.getZendesk();
        AppProperties.OAuthConfig oauthConfig = config.getOauth();

        String body = buildFormBody(
                "grant_type", "refresh_token",
                "refresh_token", refreshToken,
                "client_id", oauthConfig.getClientId(),
                "client_secret", oauthConfig.getClientSecret()
        );

        return postTokenRequest(config.getSubdomain(), body);
    }

    private HttpServer startCallbackServer(int port, String expectedState, String codeVerifier,
                                           String redirectUri, AppProperties.ZendeskConfig config) throws IOException {
        SynchronousQueue<String> codeQueue = new SynchronousQueue<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/callback", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            Map<String, String> params = parseQueryParams(query);

            String returnedState = params.get("state");
            String error = params.get("error");
            String code = params.get("code");

            String result;
            String responseHtml;

            if (error != null) {
                result = "ERROR:" + error;
                responseHtml = buildHtmlResponse("Authentication failed", "Error: " + error + ". You may close this tab.");
            } else if (!expectedState.equals(returnedState)) {
                result = "ERROR:state_mismatch";
                responseHtml = buildHtmlResponse("Authentication failed", "State mismatch. You may close this tab.");
            } else if (code == null || code.isBlank()) {
                result = "ERROR:no_code";
                responseHtml = buildHtmlResponse("Authentication failed", "No authorization code received. You may close this tab.");
            } else {
                result = code;
                responseHtml = buildHtmlResponse("Authentication successful",
                        "You have been authenticated. You may close this tab and return to Claude.");
            }

            byte[] bytes = responseHtml.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }

            codeQueue.offer(result);
        });

        server.setExecutor(Executors.newSingleThreadExecutor());
        server.start();
        logger.info("OAuth callback server started on port {}", port);

        executor.submit(() -> {
            try {
                String code = codeQueue.poll(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

                if (code == null) {
                    logger.warn("Zendesk OAuth flow timed out after {} seconds", CALLBACK_TIMEOUT_SECONDS);
                } else if (code.startsWith("ERROR:")) {
                    logger.warn("Zendesk OAuth flow failed: {}", code.substring(6));
                } else {
                    ZendeskTokens tokens = exchangeCode(config, code, codeVerifier, redirectUri);
                    tokenStore.save(tokens);
                    logger.info("Zendesk OAuth tokens saved successfully");
                }
            } catch (Exception e) {
                logger.error("Zendesk OAuth background task failed", e);
            } finally {
                server.stop(0);
                authInProgress.set(false);
                logger.info("OAuth callback server stopped");
            }
        });

        return server;
    }

    private ZendeskTokens exchangeCode(AppProperties.ZendeskConfig config, String code,
                                       String codeVerifier, String redirectUri)
            throws IOException, InterruptedException {
        AppProperties.OAuthConfig oauthConfig = config.getOauth();

        String body = buildFormBody(
                "grant_type", "authorization_code",
                "code", code,
                "client_id", oauthConfig.getClientId(),
                "client_secret", oauthConfig.getClientSecret(),
                "redirect_uri", redirectUri,
                "code_verifier", codeVerifier
        );

        return postTokenRequest(config.getSubdomain(), body);
    }

    private ZendeskTokens postTokenRequest(String subdomain, String formBody)
            throws IOException, InterruptedException {
        String url = String.format("https://%s.zendesk.com/oauth/tokens", subdomain);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(formBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new IOException("Token request failed: HTTP " + response.statusCode() + " — " + response.body());
        }

        return parseTokenResponse(response.body());
    }

    private ZendeskTokens parseTokenResponse(String jsonBody) {
        JsonObject json = JsonParser.parseString(jsonBody).getAsJsonObject();
        ZendeskTokens tokens = new ZendeskTokens();
        tokens.setAccessToken(json.get("access_token").getAsString());
        if (json.has("refresh_token") && !json.get("refresh_token").isJsonNull()) {
            tokens.setRefreshToken(json.get("refresh_token").getAsString());
        }
        tokens.setTokenType(json.has("token_type") ? json.get("token_type").getAsString() : "Bearer");
        tokens.setScope(json.has("scope") ? json.get("scope").getAsString() : "");
        long expiresIn = json.has("expires_in") ? json.get("expires_in").getAsLong() : 7200L;
        tokens.setExpiresAtEpochMs(System.currentTimeMillis() + (expiresIn * 1000L));
        return tokens;
    }

    private String buildAuthUrl(AppProperties.ZendeskConfig config, String redirectUri,
                                String codeChallenge, String state) {
        AppProperties.OAuthConfig oauthConfig = config.getOauth();
        String scope = oauthConfig.getScope() != null ? oauthConfig.getScope() : "read";

        return String.format(
                "https://%s.zendesk.com/oauth/authorizations/new"
                        + "?response_type=code"
                        + "&client_id=%s"
                        + "&redirect_uri=%s"
                        + "&scope=%s"
                        + "&state=%s"
                        + "&code_challenge=%s"
                        + "&code_challenge_method=S256",
                config.getSubdomain(),
                URLEncoder.encode(oauthConfig.getClientId(), StandardCharsets.UTF_8),
                URLEncoder.encode(redirectUri, StandardCharsets.UTF_8),
                URLEncoder.encode(scope, StandardCharsets.UTF_8),
                URLEncoder.encode(state, StandardCharsets.UTF_8),
                URLEncoder.encode(codeChallenge, StandardCharsets.UTF_8)
        );
    }

    private void openBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception e) {
            logger.debug("Desktop.browse() failed: {}", e.getMessage());
        }

        String os = System.getProperty("os.name").toLowerCase();
        try {
            if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else if (os.contains("nix") || os.contains("nux")) {
                new ProcessBuilder("xdg-open", url).start();
            } else if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else {
                logger.warn("Cannot determine OS for browser open. User must visit URL manually.");
            }
        } catch (IOException e) {
            logger.warn("Failed to open browser: {}", e.getMessage());
        }
    }

    private String generateRandom() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String computeCodeChallenge(String codeVerifier) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private String buildFormBody(String... pairs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (i > 0) sb.append("&");
            sb.append(URLEncoder.encode(pairs[i], StandardCharsets.UTF_8));
            sb.append("=");
            sb.append(URLEncoder.encode(pairs[i + 1], StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private Map<String, String> parseQueryParams(String query) {
        Map<String, String> params = new HashMap<>();
        if (query == null || query.isBlank()) return params;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                params.put(
                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                );
            }
        }
        return params;
    }

    private String buildHtmlResponse(String title, String message) {
        return "<!DOCTYPE html><html><head><title>" + title + "</title></head>"
                + "<body><h2>" + title + "</h2><p>" + message + "</p></body></html>";
    }
}
