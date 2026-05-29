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

package org.spt.mcp.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.config.AppProperties;
import org.spt.mcp.core.HttpClientUtil;
import org.spt.mcp.core.PiiRedactor;
import org.springframework.stereotype.Service;
import org.spt.mcp.oauth.ZendeskAuthProvider;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class ZendeskService {

    private static final Logger logger = LoggerFactory.getLogger(ZendeskService.class);

    private static final Set<String> LOW_VALUE_TERMS = Set.of(
            "hello", "greetings", "dear", "regards", "thanks",
            "thank", "hope", "please", "kindly", "appreciate",
            "when", "while", "after", "before", "then",
            "recently", "currently", "sometimes", "occasionally",
            "still", "already", "since", "always", "usually",
            "periodically", "intermittently", "frequently",
            "also", "just", "even", "only", "very", "much",
            "more", "most", "however", "although", "despite",
            "basically", "actually", "apparently",
            "specifically", "particularly", "additionally",
            "furthermore", "unfortunately",
            "been", "were", "have", "does", "will",
            "would", "could", "should",
            "this", "that", "these", "those", "their", "there",
            "which", "other", "each", "some",
            "certain", "same", "another", "several",
            "about", "into", "from", "with", "between",
            "within", "without",
            "using", "getting", "having", "trying", "being",
            "doing", "happening", "seeing", "showing", "going",
            "looking", "coming", "making", "taking",
            "encountering", "experiencing", "encountered",
            "received", "following", "noticed", "wondering",
            "writing", "reaching", "reporting", "attempting",
            "reproducing", "implemented", "during", "wanted",
            "seems", "appears", "observed",
            "attached", "attaching", "included", "including",
            "regarding", "related", "mentioned", "described",
            "confirmed", "checked", "tested", "noted",
            "reported", "identified", "investigated",
            "information", "description", "screenshot",
            "previously", "reproduce", "reproducible"
    );

    private final AppProperties appProperties;
    private final PiiRedactor redactor;
    private final HttpClientUtil httpClientUtil;
    private final ZendeskAuthProvider authProvider;
    private final Gson gson;

    public ZendeskService(AppProperties appProperties, PiiRedactor redactor,
                          HttpClientUtil httpClientUtil, ZendeskAuthProvider authProvider) {
        this.appProperties = appProperties;
        this.redactor = redactor;
        this.httpClientUtil = httpClientUtil;
        this.authProvider = authProvider;
        this.gson = new Gson();
    }

    public String searchTickets(String query, String tag) {
        List<String> tags = (tag != null && !tag.isBlank()) ? List.of(tag) : null;
        return searchTickets(query, tags);
    }

    public String searchTickets(String query, List<String> tags) {
        if (!appProperties.getZendesk().isEnabled()) {
            return "Zendesk integration is disabled";
        }

        try {
            StringBuilder searchQuery = new StringBuilder("type:ticket ");
            if (query != null && !query.isBlank()) {
                searchQuery.append(query);
            }
            searchQuery.append(buildTagQuery(tags));

            String encodedQuery = URLEncoder.encode(searchQuery.toString(), StandardCharsets.UTF_8);
            String url = String.format("https://%s.zendesk.com/api/v2/search.json?query=%s",
                    appProperties.getZendesk().getSubdomain(), encodedQuery);

            HttpResponse<String> response = sendRequest(url);
            if (response.statusCode() != 200) {
                return "Error searching tickets: HTTP " + response.statusCode();
            }

            return formatSearchResults(response.body());
        } catch (ZendeskAuthRequiredException e) {
            return e.getMessage();
        } catch (Exception e) {
            logger.error("Failed to search tickets", e);
            return "Error searching tickets: " + e.getMessage();
        }
    }

    public record TicketResult(String text, List<Path> inlineImages) {}

    public TicketResult getTicketResult(String ticketId) {
        if (!appProperties.getZendesk().isEnabled()) {
            return new TicketResult("Zendesk integration is disabled", List.of());
        }

        try {
            String ticketUrl = String.format("https://%s.zendesk.com/api/v2/tickets/%s.json",
                    appProperties.getZendesk().getSubdomain(), ticketId);
            String commentsUrl = String.format("https://%s.zendesk.com/api/v2/tickets/%s/comments.json",
                    appProperties.getZendesk().getSubdomain(), ticketId);

            HttpResponse<String> ticketResponse = sendRequest(ticketUrl);
            HttpResponse<String> commentsResponse = sendRequest(commentsUrl);

            if (ticketResponse.statusCode() != 200) {
                return new TicketResult("Error getting ticket: HTTP " + ticketResponse.statusCode(), List.of());
            }

            // Attachments are not downloaded here — pass null so formatTicketDetails lists metadata only.
            // Use get_ticket_attachments to download them.
            String text = formatTicketDetails(ticketResponse.body(), commentsResponse.body(), null);
            return new TicketResult(text, List.of());
        } catch (ZendeskAuthRequiredException e) {
            return new TicketResult(e.getMessage(), List.of());
        } catch (Exception e) {
            logger.error("Failed to get ticket: {}", ticketId, e);
            return new TicketResult("Error getting ticket: " + e.getMessage(), List.of());
        }
    }

    public TicketResult getTicketAttachmentsResult(String ticketId) {
        if (!appProperties.getZendesk().isEnabled()) {
            return new TicketResult("Zendesk integration is disabled", List.of());
        }

        try {
            String commentsUrl = String.format("https://%s.zendesk.com/api/v2/tickets/%s/comments.json",
                    appProperties.getZendesk().getSubdomain(), ticketId);

            HttpResponse<String> commentsResponse = sendRequest(commentsUrl);

            AttachmentResult attachments = downloadAttachments(ticketId, commentsResponse.body());
            String text = formatAttachmentsText(ticketId, commentsResponse.body(), attachments);
            return new TicketResult(text, attachments.inlineImages);
        } catch (ZendeskAuthRequiredException e) {
            return new TicketResult(e.getMessage(), List.of());
        } catch (Exception e) {
            logger.error("Failed to get attachments for ticket: {}", ticketId, e);
            return new TicketResult("Error getting attachments: " + e.getMessage(), List.of());
        }
    }

    public String getTicket(String ticketId) {
        return getTicketResult(ticketId).text();
    }

    public String findSimilarTickets(String issue, String tag) {
        List<String> tags = (tag != null && !tag.isBlank()) ? List.of(tag) : null;
        return findSimilarTickets(issue, tags);
    }

    public String findSimilarTickets(String issue, List<String> tags) {
        if (!appProperties.getZendesk().isEnabled()) {
            return "Zendesk integration is disabled";
        }

        try {
            String[] words = issue.split("\\s+");
            List<String> keyTerms = extractKeyTerms(words, 5);

            StringBuilder searchQuery = new StringBuilder("type:ticket ");
            searchQuery.append(String.join(" ", keyTerms));
            searchQuery.append(buildTagQuery(tags));

            String encodedQuery = URLEncoder.encode(searchQuery.toString(), StandardCharsets.UTF_8);
            String url = String.format("https://%s.zendesk.com/api/v2/search.json?query=%s",
                    appProperties.getZendesk().getSubdomain(), encodedQuery);

            HttpResponse<String> response = sendRequest(url);
            if (response.statusCode() != 200) {
                return "Error finding similar tickets: HTTP " + response.statusCode();
            }

            return formatSearchResults(response.body());
        } catch (ZendeskAuthRequiredException e) {
            return e.getMessage();
        } catch (Exception e) {
            logger.error("Failed to find similar tickets", e);
            return "Error finding similar tickets: " + e.getMessage();
        }
    }

    private String buildTagQuery(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "";
        }
        if (tags.size() == 1) {
            return " tags:" + tags.get(0);
        }
        String tagQueries = tags.stream()
                .map(t -> "tags:" + t)
                .collect(Collectors.joining(" OR "));
        return " (" + tagQueries + ")";
    }

    private List<String> extractKeyTerms(String[] words, int maxTerms) {
        List<String> candidates = new ArrayList<>();
        for (String word : words) {
            String cleaned = word.replaceAll("[^a-zA-Z0-9_.]", "");
            for (String part : cleaned.split("\\.")) {
                if (part.length() > 2) {
                    candidates.add(part);
                }
            }
        }

        candidates.sort((a, b) -> Integer.compare(scoreTerm(b), scoreTerm(a)));

        List<String> selected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String term : candidates) {
            if (selected.size() >= maxTerms) break;
            if (seen.add(term.toLowerCase())) {
                selected.add(term);
            }
        }
        return selected;
    }

    private int scoreTerm(String term) {
        int score = term.length();
        if (LOW_VALUE_TERMS.contains(term.toLowerCase())) score -= 15;
        if (term.length() > 1 && term.substring(1).matches(".*[A-Z].*[a-z].*|.*[a-z].*[A-Z].*")) score += 15;
        if (term.contains("_")) score += 15;
        if (term.matches(".*\\d.*")) score += 10;
        if (term.equals(term.toUpperCase()) && term.length() >= 2 && term.matches(".*[A-Z].*")) score += 20;
        return score;
    }

    private HttpResponse<String> sendRequest(String url) throws java.io.IOException, InterruptedException {
        ZendeskAuthProvider.AuthCredential cred = authProvider.getCredential();
        return switch (cred.mode()) {
            case BASIC  -> httpClientUtil.sendGet(url, cred.value());
            case BEARER -> httpClientUtil.sendGetBearer(url, cred.value());
            case PENDING -> throw new ZendeskAuthRequiredException(cred.value());
        };
    }

    private String formatSearchResults(String jsonResponse) {
        JsonObject json = gson.fromJson(jsonResponse, JsonObject.class);
        JsonArray results = json.getAsJsonArray("results");

        if (results == null || results.isEmpty()) {
            return "No tickets found";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Found ").append(results.size()).append(" ticket(s):\n\n");

        for (JsonElement element : results) {
            JsonObject ticket = element.getAsJsonObject();
            sb.append("---\n");
            sb.append("ID: ").append(ticket.get("id")).append("\n");
            sb.append("Subject: ").append(redactor.redact(getStringOrEmpty(ticket, "subject"))).append("\n");
            sb.append("Status: ").append(getStringOrEmpty(ticket, "status")).append("\n");
            sb.append("Created: ").append(getStringOrEmpty(ticket, "created_at")).append("\n");

            String description = getStringOrEmpty(ticket, "description");
            if (description.length() > 200) {
                description = description.substring(0, 200) + "...";
            }
            sb.append("Description: ").append(redactor.redact(description)).append("\n");
        }

        return sb.toString();
    }

    private String formatTicketDetails(String ticketJson, String commentsJson, AttachmentResult attachments) {
        JsonObject ticketWrapper = gson.fromJson(ticketJson, JsonObject.class);
        JsonObject ticket = ticketWrapper.getAsJsonObject("ticket");

        StringBuilder sb = new StringBuilder();
        sb.append("Ticket #").append(ticket.get("id")).append("\n");
        sb.append("Subject: ").append(redactor.redact(getStringOrEmpty(ticket, "subject"))).append("\n");
        sb.append("Status: ").append(getStringOrEmpty(ticket, "status")).append("\n");
        sb.append("Priority: ").append(getStringOrEmpty(ticket, "priority")).append("\n");
        sb.append("Created: ").append(getStringOrEmpty(ticket, "created_at")).append("\n");
        sb.append("Updated: ").append(getStringOrEmpty(ticket, "updated_at")).append("\n");

        JsonArray tags = ticket.getAsJsonArray("tags");
        if (tags != null && !tags.isEmpty()) {
            sb.append("Tags: ");
            List<String> tagList = new ArrayList<>();
            for (JsonElement tag : tags) {
                tagList.add(tag.getAsString());
            }
            sb.append(String.join(", ", tagList)).append("\n");
        }

        // Custom fields
        Map<String, String> customFields = extractCustomFields(ticket);
        for (Map.Entry<String, String> entry : customFields.entrySet()) {
            sb.append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }

        sb.append("\nDescription:\n");
        sb.append(redactor.redact(getStringOrEmpty(ticket, "description"))).append("\n");

        if (commentsJson != null) {
            JsonObject commentsWrapper = gson.fromJson(commentsJson, JsonObject.class);
            JsonArray comments = commentsWrapper.getAsJsonArray("comments");

            if (comments != null && !comments.isEmpty()) {
                sb.append("\n--- Comments ---\n");
                for (JsonElement element : comments) {
                    JsonObject comment = element.getAsJsonObject();
                    String commentId = comment.get("id").getAsString();
                    sb.append("\n[").append(getStringOrEmpty(comment, "created_at")).append("]\n");
                    sb.append(redactor.redact(getStringOrEmpty(comment, "body"))).append("\n");

                    if (attachments != null) {
                        List<String> downloaded = attachments.downloaded.getOrDefault(commentId, List.of());
                        if (!downloaded.isEmpty()) {
                            sb.append("Attachments (downloaded):\n");
                            for (String path : downloaded) {
                                sb.append("  - ").append(path).append("\n");
                            }
                        }

                        List<String> unrecognized = attachments.unrecognized.getOrDefault(commentId, List.of());
                        if (!unrecognized.isEmpty()) {
                            sb.append("Attachments (unrecognized - manual review required):\n");
                            for (String entry : unrecognized) {
                                sb.append("  - ").append(entry).append("\n");
                                sb.append("    ⚠ File type not configured for download. View manually and report findings back to continue the review.\n");
                            }
                        }

                        List<String> oversized = attachments.oversized.getOrDefault(commentId, List.of());
                        if (!oversized.isEmpty()) {
                            sb.append("Attachments (too large - manual review required):\n");
                            for (String entry : oversized) {
                                sb.append("  - ").append(entry).append("\n");
                                sb.append("    ⚠ Exceeds configured size limit. Download manually and report findings back to continue the review.\n");
                            }
                        }
                    } else {
                        JsonArray attArray = comment.getAsJsonArray("attachments");
                        if (attArray != null && !attArray.isEmpty()) {
                            sb.append("Attachments (use get_ticket_attachments to download):\n");
                            for (JsonElement attEl : attArray) {
                                JsonObject att = attEl.getAsJsonObject();
                                String fileName = getStringOrEmpty(att, "file_name");
                                long size = att.has("size") && !att.get("size").isJsonNull()
                                        ? att.get("size").getAsLong() : 0;
                                String sizeFmt = size > 0 ? String.format(" (%.1f KB)", size / 1024.0) : "";
                                sb.append("  - ").append(fileName).append(sizeFmt).append("\n");
                            }
                        }
                    }
                }
            }
        }

        return sb.toString();
    }

    private Map<String, String> extractCustomFields(JsonObject ticket) {
        Map<String, String> customFields = new HashMap<>();

        JsonArray fields = ticket.getAsJsonArray("custom_fields");
        if (fields == null) {
            return customFields;
        }

        List<AppProperties.CustomField> configuredFields = appProperties.getZendesk().getCustomFields();
        if (configuredFields == null || configuredFields.isEmpty()) {
            return customFields;
        }

        Map<Long, String> fieldIdToName = new HashMap<>();
        for (AppProperties.CustomField cf : configuredFields) {
            fieldIdToName.put(cf.getId(), cf.getName());
        }

        for (JsonElement element : fields) {
            JsonObject field = element.getAsJsonObject();
            long fieldId = field.get("id").getAsLong();

            String fieldName = fieldIdToName.get(fieldId);
            if (fieldName != null) {
                JsonElement valueElement = field.get("value");
                if (valueElement != null && !valueElement.isJsonNull()) {
                    String value = valueElement.isJsonPrimitive()
                            ? valueElement.getAsString()
                            : valueElement.toString();
                    customFields.put(fieldName, value);
                }
            }
        }

        return customFields;
    }

    private String getStringOrEmpty(JsonObject obj, String field) {
        JsonElement element = obj.get(field);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        return element.getAsString();
    }

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp");

    private static final Pattern HTML_IMG_SRC = Pattern.compile(
            "<img\\s[^>]*?src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private boolean isAllowedHost(String url) {
        try {
            String host = URI.create(url).getHost();
            List<String> allowedHosts = appProperties.getZendesk().getAttachmentAllowedHosts();
            if (allowedHosts == null || allowedHosts.isEmpty()) return false;
            return allowedHosts.stream().anyMatch(h -> h.equalsIgnoreCase(host));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean downloadToFile(String url, Path destFile) {
        if (!isAllowedHost(url)) {
            logger.warn("Blocked download from untrusted host: {}", url);
            return false;
        }
        try {
            Files.createDirectories(destFile.getParent());
            ZendeskAuthProvider.AuthCredential cred = authProvider.getCredential();
            return switch (cred.mode()) {
                case BASIC  -> httpClientUtil.downloadFile(url, cred.value(), destFile);
                case BEARER -> httpClientUtil.downloadFileBearer(url, cred.value(), destFile);
                case PENDING -> throw new ZendeskAuthRequiredException(cred.value());
            };
        } catch (ZendeskAuthRequiredException e) {
            throw e;
        } catch (Exception e) {
            logger.error("Failed to download {} to {}", url, destFile, e);
            return false;
        }
    }

    private String formatAttachmentsText(String ticketId, String commentsJson, AttachmentResult attachments) {
        StringBuilder sb = new StringBuilder();
        sb.append("Attachments for ticket #").append(ticketId).append("\n\n");

        if (commentsJson == null) return sb.toString();

        JsonObject commentsWrapper = gson.fromJson(commentsJson, JsonObject.class);
        JsonArray comments = commentsWrapper.getAsJsonArray("comments");
        if (comments == null) return sb.toString();

        for (JsonElement element : comments) {
            JsonObject comment = element.getAsJsonObject();
            String commentId = comment.get("id").getAsString();

            List<String> downloaded = attachments.downloaded.getOrDefault(commentId, List.of());
            List<String> unrecognized = attachments.unrecognized.getOrDefault(commentId, List.of());
            List<String> oversized = attachments.oversized.getOrDefault(commentId, List.of());

            if (downloaded.isEmpty() && unrecognized.isEmpty() && oversized.isEmpty()) continue;

            sb.append("[Comment ").append(commentId)
              .append(" — ").append(getStringOrEmpty(comment, "created_at")).append("]\n");

            if (!downloaded.isEmpty()) {
                sb.append("Downloaded:\n");
                for (String path : downloaded) sb.append("  - ").append(path).append("\n");
            }
            if (!unrecognized.isEmpty()) {
                sb.append("Unrecognized (manual review required):\n");
                for (String entry : unrecognized) {
                    sb.append("  - ").append(entry).append("\n");
                    sb.append("    ⚠ File type not configured for download. View manually and report findings back to continue the review.\n");
                }
            }
            if (!oversized.isEmpty()) {
                sb.append("Too large (manual review required):\n");
                for (String entry : oversized) {
                    sb.append("  - ").append(entry).append("\n");
                    sb.append("    ⚠ Exceeds configured size limit. Download manually and report findings back to continue the review.\n");
                }
            }
        }

        return sb.toString();
    }

    private AttachmentResult downloadAttachments(String ticketId, String commentsJson) {
        AttachmentResult result = new AttachmentResult();

        String rawDir = appProperties.getZendesk().getAttachmentDir();
        String extensions = appProperties.getZendesk().getAttachmentExtensions();
        long maxBytes = appProperties.getZendesk().getAttachmentMaxSizeBytes();

        if (rawDir == null || rawDir.isBlank() || extensions == null || extensions.isBlank()) {
            return result;
        }

        String resolvedDir = rawDir.replace("${HOME}", System.getProperty("user.home"))
                                   .replace("~", System.getProperty("user.home"));

        Set<String> allowedExtensions = Set.of(extensions.split(",")).stream()
                .map(e -> e.trim().toLowerCase())
                .collect(Collectors.toSet());

        if (commentsJson == null) return result;

        JsonObject commentsWrapper = gson.fromJson(commentsJson, JsonObject.class);
        JsonArray comments = commentsWrapper.getAsJsonArray("comments");
        if (comments == null) return result;

        for (JsonElement element : comments) {
            JsonObject comment = element.getAsJsonObject();
            String commentId = comment.get("id").getAsString();

            // Track content_urls from structured attachments so we don't re-download them from html_body
            Set<String> processedUrls = new HashSet<>();

            // --- Structured attachments ---
            JsonArray attachmentArray = comment.getAsJsonArray("attachments");
            if (attachmentArray != null && !attachmentArray.isEmpty()) {
                for (JsonElement attEl : attachmentArray) {
                    JsonObject att = attEl.getAsJsonObject();
                    String attachmentId = att.get("id").getAsString();
                    String fileName = getStringOrEmpty(att, "file_name");
                    String contentUrl = getStringOrEmpty(att, "content_url");
                    long size = att.has("size") && !att.get("size").isJsonNull() ? att.get("size").getAsLong() : 0;

                    processedUrls.add(contentUrl);

                    String ext = "";
                    int dot = fileName.lastIndexOf('.');
                    if (dot >= 0) ext = fileName.substring(dot + 1).toLowerCase();

                    boolean isImage = IMAGE_EXTENSIONS.contains(ext);

                    if (!allowedExtensions.contains(ext)) {
                        result.unrecognized.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(fileName + " [" + contentUrl + "]");
                        continue;
                    }

                    if (maxBytes > 0 && size > maxBytes) {
                        String sizeMb = String.format("%.1f MB", size / (1024.0 * 1024.0));
                        result.oversized.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(fileName + " (" + sizeMb + ") [" + contentUrl + "]");
                        continue;
                    }

                    Path destDir = Paths.get(resolvedDir, ticketId, commentId);
                    Path destFile = destDir.resolve(attachmentId + "_" + fileName);

                    if (Files.exists(destFile) && destFile.toFile().length() > 0) {
                        result.downloaded.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(destFile.toString());
                        if (isImage) result.inlineImages.add(destFile);
                        continue;
                    }

                    if (downloadToFile(contentUrl, destFile)) {
                        result.downloaded.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(destFile.toString());
                        if (isImage) result.inlineImages.add(destFile);
                    } else {
                        logger.warn("Non-200 response downloading attachment {} for ticket {}", fileName, ticketId);
                    }
                }
            }

            // --- Inline images from html_body ---
            String htmlBody = getStringOrEmpty(comment, "html_body");
            if (!htmlBody.isBlank()) {
                Matcher matcher = HTML_IMG_SRC.matcher(htmlBody);
                int inlineIndex = 0;
                while (matcher.find()) {
                    String imgUrl = matcher.group(1);

                    // Only download images from allowed Zendesk hosts
                    if (!isAllowedHost(imgUrl)) continue;
                    if (processedUrls.contains(imgUrl)) continue;
                    processedUrls.add(imgUrl);

                    // Derive filename from URL query param or generate one
                    String fileName = extractFileNameFromUrl(imgUrl, inlineIndex++);
                    String ext = "";
                    int dot = fileName.lastIndexOf('.');
                    if (dot >= 0) ext = fileName.substring(dot + 1).toLowerCase();

                    if (!IMAGE_EXTENSIONS.contains(ext)) {
                        // Default to png if we can't determine extension
                        fileName = fileName + ".png";
                    }

                    Path destDir = Paths.get(resolvedDir, ticketId, commentId);
                    Path destFile = destDir.resolve("inline_" + fileName);

                    if (Files.exists(destFile) && destFile.toFile().length() > 0) {
                        result.downloaded.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(destFile.toString());
                        result.inlineImages.add(destFile);
                        continue;
                    }

                    if (downloadToFile(imgUrl, destFile)) {
                        result.downloaded.computeIfAbsent(commentId, k -> new ArrayList<>())
                                .add(destFile.toString());
                        result.inlineImages.add(destFile);
                    } else {
                        logger.warn("Non-200 response downloading inline image {} for ticket {}", fileName, ticketId);
                    }
                }
            }
        }

        return result;
    }

    private String extractFileNameFromUrl(String url, int fallbackIndex) {
        // Try to get filename from ?name= query parameter
        int nameIdx = url.indexOf("name=");
        if (nameIdx >= 0) {
            String name = url.substring(nameIdx + 5);
            int ampIdx = name.indexOf('&');
            if (ampIdx >= 0) name = name.substring(0, ampIdx);
            if (!name.isBlank()) return name;
        }
        return "inline_image_" + fallbackIndex + ".png";
    }

    private static class AttachmentResult {
        final Map<String, List<String>> downloaded = new HashMap<>();
        final Map<String, List<String>> unrecognized = new HashMap<>();
        final Map<String, List<String>> oversized = new HashMap<>();
        final List<Path> inlineImages = new ArrayList<>();
    }

    private static class ZendeskAuthRequiredException extends RuntimeException {
        ZendeskAuthRequiredException(String message) {
            super(message);
        }
    }
}
