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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.spt.mcp.config.AppProperties;

import java.net.http.HttpResponse;
import java.util.regex.Pattern;

/**
 * Business logic for Jira integration.
 * Sits between JiraClient and MCP tools.
 * Formats responses as compact readable text.
 */
@Service
@ConditionalOnProperty(prefix = "app.jira", name = "api-token")
public class JiraService {

    private static final Logger logger = LoggerFactory.getLogger(JiraService.class);

    private static final Pattern ISSUE_KEY_PATTERN = Pattern.compile("[A-Z][A-Z0-9]+-\\d+");
    private static final Pattern PROJECT_KEY_PATTERN = Pattern.compile("[A-Z][A-Z0-9]+");
    private static final int DEFAULT_MAX_RESULTS = 20;
    private static final int MAX_MAX_RESULTS = 50;
    private static final int SEARCH_DESCRIPTION_LIMIT = 500;

    private final JiraClient jiraClient;
    private final AppProperties appProperties;
    private final Gson gson;

    public JiraService(JiraClient jiraClient, AppProperties appProperties) {
        this.jiraClient = jiraClient;
        this.appProperties = appProperties;
        this.gson = new Gson();
    }

    public boolean isEnabled() {
        return appProperties.getJira().isEnabled();
    }

    /**
     * Search Jira issues by JQL query.
     */
    public String searchIssues(String query, Integer maxResults) {
        if (!isEnabled()) {
            return "Jira integration is disabled";
        }

        if (query == null || query.isBlank()) {
            return "Error: JQL query is required";
        }

        int limit = DEFAULT_MAX_RESULTS;
        if (maxResults != null) {
            limit = Math.min(Math.max(maxResults, 1), MAX_MAX_RESULTS);
        }

        try {
            HttpResponse<String> response = jiraClient.searchIssues(query, limit);
            String errorMessage = checkHttpError(response, "searching issues");
            if (errorMessage != null) {
                return errorMessage;
            }

            return formatSearchResults(response.body());
        } catch (Exception e) {
            logger.error("Failed to search Jira issues", e);
            return "Error searching issues: " + e.getMessage();
        }
    }

    /**
     * Get a single Jira issue by key.
     */
    public String getIssue(String issueKey) {
        if (!isEnabled()) {
            return "Jira integration is disabled";
        }

        if (issueKey == null || !ISSUE_KEY_PATTERN.matcher(issueKey).matches()) {
            return "Error: Invalid issue key format. Expected pattern like PDF-1234.";
        }

        try {
            HttpResponse<String> response = jiraClient.getIssue(issueKey);
            String errorMessage = checkHttpError(response, "getting issue");
            if (errorMessage != null) {
                return errorMessage;
            }

            return formatIssueDetails(response.body());
        } catch (Exception e) {
            logger.error("Failed to get Jira issue: {}", issueKey, e);
            return "Error getting issue: " + e.getMessage();
        }
    }

    /**
     * Get create fields for a project and issue type.
     */
    public String getCreateFields(String projectKey, String issueType) {
        if (!isEnabled()) {
            return "Jira integration is disabled";
        }

        if (projectKey == null || !PROJECT_KEY_PATTERN.matcher(projectKey).matches()) {
            return "Error: Invalid project key format. Expected pattern like WEB or PDF.";
        }

        if (issueType == null || issueType.isBlank()) {
            issueType = "Bug";
        }

        try {
            // Step 1: Resolve issue type name to ID
            HttpResponse<String> typesResponse = jiraClient.getIssueTypes(projectKey);
            String typesError = checkHttpError(typesResponse, "getting issue types");
            if (typesError != null) {
                return typesError;
            }

            String issueTypeId = resolveIssueTypeId(typesResponse.body(), issueType);
            if (issueTypeId == null) {
                return "Error: Issue type '" + issueType + "' not found in project " + projectKey;
            }

            // Step 2: Get fields for that issue type
            HttpResponse<String> fieldsResponse = jiraClient.getCreateFields(projectKey, issueTypeId);
            String fieldsError = checkHttpError(fieldsResponse, "getting create fields");
            if (fieldsError != null) {
                return fieldsError;
            }

            return formatCreateFields(fieldsResponse.body(), projectKey, issueType);
        } catch (Exception e) {
            logger.error("Failed to get create fields for project: {}", projectKey, e);
            return "Error getting create fields: " + e.getMessage();
        }
    }

    // --- HTTP error checking ---

    private String checkHttpError(HttpResponse<String> response, String operation) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return null;
        }

        return switch (status) {
            case 401 -> "Error: Jira authentication failed. Check email and API token configuration.";
            case 403 -> "Error: Jira access denied. The API token may lack permissions for this operation.";
            case 404 -> "Error: Not found. The requested resource does not exist in Jira.";
            case 429 -> "Error: Jira rate limit exceeded. Try again shortly.";
            default -> "Error " + operation + ": HTTP " + status;
        };
    }

    // --- Response formatting ---

    private String formatSearchResults(String jsonResponse) {
        try {
            JsonObject json = gson.fromJson(jsonResponse, JsonObject.class);
            JsonArray issues = json.getAsJsonArray("issues");
            int total = json.has("total") ? json.get("total").getAsInt() : 0;

            if (issues == null || issues.isEmpty()) {
                return "No issues found";
            }

            StringBuilder sb = new StringBuilder();
            sb.append("Showing ").append(issues.size()).append(" of ").append(total).append(" issue(s):\n\n");

            for (JsonElement element : issues) {
                JsonObject issue = element.getAsJsonObject();
                JsonObject fields = issue.getAsJsonObject("fields");

                sb.append("---\n");
                sb.append("Key: ").append(getStringOrEmpty(issue, "key")).append("\n");
                sb.append("Summary: ").append(getStringOrEmpty(fields, "summary")).append("\n");
                sb.append("Status: ").append(getNestedName(fields, "status")).append("\n");
                sb.append("Priority: ").append(getNestedName(fields, "priority")).append("\n");
                sb.append("Assignee: ").append(getNestedDisplayName(fields, "assignee")).append("\n");
                sb.append("Created: ").append(getStringOrEmpty(fields, "created")).append("\n");
                sb.append("Updated: ").append(getStringOrEmpty(fields, "updated")).append("\n");
                sb.append("Resolution: ").append(getNestedName(fields, "resolution")).append("\n");

                // Labels
                JsonArray labels = fields.getAsJsonArray("labels");
                if (labels != null && !labels.isEmpty()) {
                    sb.append("Labels: ");
                    for (int i = 0; i < labels.size(); i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(labels.get(i).getAsString());
                    }
                    sb.append("\n");
                }

                // Description (truncated)
                String description = getStringOrEmpty(fields, "description");
                if (!description.isEmpty()) {
                    if (description.length() > SEARCH_DESCRIPTION_LIMIT) {
                        description = description.substring(0, SEARCH_DESCRIPTION_LIMIT) + "...";
                    }
                    sb.append("Description: ").append(description).append("\n");
                }
            }

            return sb.toString();
        } catch (Exception e) {
            logger.error("Failed to parse Jira search response", e);
            return "Error: Failed to parse Jira response";
        }
    }

    private String formatIssueDetails(String jsonResponse) {
        try {
            JsonObject issue = gson.fromJson(jsonResponse, JsonObject.class);
            JsonObject fields = issue.getAsJsonObject("fields");

            StringBuilder sb = new StringBuilder();
            sb.append("Issue: ").append(getStringOrEmpty(issue, "key")).append("\n");
            sb.append("Summary: ").append(getStringOrEmpty(fields, "summary")).append("\n");
            sb.append("Type: ").append(getNestedName(fields, "issuetype")).append("\n");
            sb.append("Status: ").append(getNestedName(fields, "status")).append("\n");
            sb.append("Priority: ").append(getNestedName(fields, "priority")).append("\n");
            sb.append("Assignee: ").append(getNestedDisplayName(fields, "assignee")).append("\n");
            sb.append("Reporter: ").append(getNestedDisplayName(fields, "reporter")).append("\n");
            sb.append("Created: ").append(getStringOrEmpty(fields, "created")).append("\n");
            sb.append("Updated: ").append(getStringOrEmpty(fields, "updated")).append("\n");
            sb.append("Resolution: ").append(getNestedName(fields, "resolution")).append("\n");
            sb.append("Resolution Date: ").append(getStringOrEmpty(fields, "resolutiondate")).append("\n");
            sb.append("Project: ").append(getNestedName(fields, "project")).append("\n");

            // Labels
            JsonArray labels = fields.getAsJsonArray("labels");
            if (labels != null && !labels.isEmpty()) {
                sb.append("Labels: ");
                for (int i = 0; i < labels.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(labels.get(i).getAsString());
                }
                sb.append("\n");
            }

            // Components
            JsonArray components = fields.getAsJsonArray("components");
            if (components != null && !components.isEmpty()) {
                sb.append("Components: ");
                for (int i = 0; i < components.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(getNestedNameFromElement(components.get(i)));
                }
                sb.append("\n");
            }

            // Fix Versions
            JsonArray fixVersions = fields.getAsJsonArray("fixVersions");
            if (fixVersions != null && !fixVersions.isEmpty()) {
                sb.append("Fix Versions: ");
                for (int i = 0; i < fixVersions.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(getNestedNameFromElement(fixVersions.get(i)));
                }
                sb.append("\n");
            }

            // Affects Versions
            JsonArray versions = fields.getAsJsonArray("versions");
            if (versions != null && !versions.isEmpty()) {
                sb.append("Affects Versions: ");
                for (int i = 0; i < versions.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(getNestedNameFromElement(versions.get(i)));
                }
                sb.append("\n");
            }

            // Description (full)
            String description = getStringOrEmpty(fields, "description");
            if (!description.isEmpty()) {
                sb.append("\nDescription:\n").append(description).append("\n");
            }

            // Comments
            JsonObject commentObj = fields.getAsJsonObject("comment");
            if (commentObj != null) {
                JsonArray comments = commentObj.getAsJsonArray("comments");
                if (comments != null && !comments.isEmpty()) {
                    sb.append("\n--- Comments (").append(comments.size()).append(") ---\n");
                    for (JsonElement element : comments) {
                        JsonObject comment = element.getAsJsonObject();
                        sb.append("\n[").append(getStringOrEmpty(comment, "created")).append("]");
                        sb.append(" ").append(getNestedDisplayName(comment, "author")).append(":\n");

                        JsonElement body = comment.get("body");
                        if (body != null && !body.isJsonNull()) {
                            sb.append(body.isJsonPrimitive() ? body.getAsString() : body.toString()).append("\n");
                        }
                    }
                }
            }

            return sb.toString();
        } catch (Exception e) {
            logger.error("Failed to parse Jira issue response", e);
            return "Error: Failed to parse Jira response";
        }
    }

    private String formatCreateFields(String jsonResponse, String projectKey, String issueType) {
        try {
            JsonObject json = gson.fromJson(jsonResponse, JsonObject.class);
            JsonArray fieldsArray = json.getAsJsonArray("values");

            if (fieldsArray == null || fieldsArray.isEmpty()) {
                return "No fields found for project " + projectKey + " issue type " + issueType;
            }

            StringBuilder required = new StringBuilder();
            StringBuilder optional = new StringBuilder();

            for (JsonElement element : fieldsArray) {
                JsonObject field = element.getAsJsonObject();
                boolean isRequired = field.has("required") && field.get("required").getAsBoolean();
                String fieldName = getStringOrEmpty(field, "name");
                String fieldId = getStringOrEmpty(field, "fieldId");

                // Skip system fields that are auto-populated
                if (fieldId.equals("project") || fieldId.equals("issuetype")) {
                    continue;
                }

                StringBuilder target = isRequired ? required : optional;
                target.append("  - ").append(fieldName);

                // Schema type
                JsonObject schema = field.getAsJsonObject("schema");
                if (schema != null) {
                    String type = getStringOrEmpty(schema, "type");
                    if (!type.isEmpty()) {
                        target.append(" (").append(type).append(")");
                    }
                }

                // Allowed values
                JsonArray allowedValues = field.getAsJsonArray("allowedValues");
                if (allowedValues != null && !allowedValues.isEmpty() && allowedValues.size() <= 20) {
                    target.append("\n    Allowed: ");
                    for (int i = 0; i < allowedValues.size(); i++) {
                        if (i > 0) target.append(", ");
                        JsonObject av = allowedValues.get(i).getAsJsonObject();
                        String name = getStringOrEmpty(av, "name");
                        if (name.isEmpty()) {
                            name = getStringOrEmpty(av, "value");
                        }
                        target.append(name);
                    }
                } else if (allowedValues != null && allowedValues.size() > 20) {
                    target.append("\n    Allowed: ").append(allowedValues.size()).append(" values (too many to list)");
                }

                target.append("\n");
            }

            StringBuilder sb = new StringBuilder();
            sb.append("Project: ").append(projectKey).append("\n");
            sb.append("Issue type: ").append(issueType).append("\n\n");

            if (required.length() > 0) {
                sb.append("Required fields:\n").append(required);
            }
            if (optional.length() > 0) {
                sb.append("\nOptional fields:\n").append(optional);
            }

            return sb.toString();
        } catch (Exception e) {
            logger.error("Failed to parse Jira create fields response", e);
            return "Error: Failed to parse Jira response";
        }
    }

    private String resolveIssueTypeId(String jsonResponse, String issueTypeName) {
        try {
            JsonObject json = gson.fromJson(jsonResponse, JsonObject.class);
            JsonArray issueTypes = json.getAsJsonArray("values");

            if (issueTypes == null) {
                return null;
            }

            for (JsonElement element : issueTypes) {
                JsonObject issueType = element.getAsJsonObject();
                String name = getStringOrEmpty(issueType, "name");
                if (name.equalsIgnoreCase(issueTypeName)) {
                    return getStringOrEmpty(issueType, "id");
                }
            }

            return null;
        } catch (Exception e) {
            logger.error("Failed to resolve issue type ID", e);
            return null;
        }
    }

    // --- JSON helpers ---

    private String getStringOrEmpty(JsonObject obj, String field) {
        if (obj == null) return "";
        JsonElement element = obj.get(field);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            return element.getAsString();
        }
        return element.toString();
    }

    private String getNestedName(JsonObject fields, String fieldName) {
        if (fields == null) return "";
        JsonElement element = fields.get(fieldName);
        if (element == null || element.isJsonNull()) {
            return "None";
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            JsonElement name = obj.get("name");
            if (name != null && !name.isJsonNull()) {
                return name.getAsString();
            }
        }
        return "None";
    }

    private String getNestedDisplayName(JsonObject fields, String fieldName) {
        if (fields == null) return "";
        JsonElement element = fields.get(fieldName);
        if (element == null || element.isJsonNull()) {
            return "Unassigned";
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            JsonElement displayName = obj.get("displayName");
            if (displayName != null && !displayName.isJsonNull()) {
                return displayName.getAsString();
            }
        }
        return "Unassigned";
    }

    private String getNestedNameFromElement(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            JsonElement name = obj.get("name");
            if (name != null && !name.isJsonNull()) {
                return name.getAsString();
            }
        }
        return "";
    }
}
