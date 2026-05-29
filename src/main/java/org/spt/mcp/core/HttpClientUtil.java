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

package org.spt.mcp.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;

/**
 * Shared utility for authenticated HTTP requests.
 * Handles Basic Auth encoding, header construction, and request execution.
 * Used by both ZendeskService and JiraClient.
 */
@Component
public class HttpClientUtil {

    private static final Logger logger = LoggerFactory.getLogger(HttpClientUtil.class);

    private final HttpClient httpClient;

    public HttpClientUtil() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Send a GET request with Basic Auth.
     *
     * @param url         the full URL to request
     * @param credentials the raw credentials string (before Base64 encoding).
     *                    Format varies by service:
     *                    - Zendesk: "email/token:apiToken"
     *                    - Jira: "email:apiToken"
     * @return the HTTP response
     */
    public HttpResponse<String> sendGet(String url, String credentials) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", encodeBasicAuth(credentials))
                .header("Content-Type", "application/json")
                .GET()
                .build();

        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Send a POST request with Basic Auth and a JSON body.
     *
     * @param url         the full URL to request
     * @param credentials the raw credentials string (before Base64 encoding)
     * @param jsonBody    the JSON request body
     * @return the HTTP response
     */
    public HttpResponse<String> sendPost(String url, String credentials, String jsonBody) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", encodeBasicAuth(credentials))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Encode credentials as a Basic Auth header value.
     *
     * @param credentials the raw credentials string
     * @return the full header value, e.g. "Basic dXNlcjpwYXNz"
     */
    /**
     * Send a GET request with Bearer token auth.
     *
     * @param url         the full URL to request
     * @param bearerToken the OAuth access token (without "Bearer " prefix)
     * @return the HTTP response
     */
    public HttpResponse<String> sendGetBearer(String url, String bearerToken) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + bearerToken)
                .header("Content-Type", "application/json")
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Send a POST request with Bearer token auth and a JSON body.
     *
     * @param url         the full URL to request
     * @param bearerToken the OAuth access token (without "Bearer " prefix)
     * @param jsonBody    the JSON request body
     * @return the HTTP response
     */
    public HttpResponse<String> sendPostBearer(String url, String bearerToken, String jsonBody) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + bearerToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    public boolean downloadFile(String url, String credentials, Path dest) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", encodeBasicAuth(credentials))
                .GET()
                .build();
        HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        logger.debug("Download [BASIC] {} -> HTTP {} body={} bytes", url, response.statusCode(), response.body().length);
        if (response.statusCode() == 200) {
            Files.write(dest, response.body());
            return true;
        }
        return false;
    }

    public boolean downloadFileBearer(String url, String bearerToken, Path dest) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + bearerToken)
                .GET()
                .build();
        HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        logger.debug("Download [BEARER] {} -> HTTP {} body={} bytes", url, response.statusCode(), response.body().length);
        if (response.statusCode() == 200) {
            Files.write(dest, response.body());
            return true;
        }
        return false;
    }

    private String encodeBasicAuth(String credentials) {
        String encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        return "Basic " + encoded;
    }
}
