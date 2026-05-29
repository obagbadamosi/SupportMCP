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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.spt.mcp.config.AppProperties;
import org.spt.mcp.core.HttpClientUtil;

import java.io.IOException;
import java.net.http.HttpResponse;

/**
 * Low-level HTTP communication with the Jira REST API v3.
 * Delegates HTTP mechanics to HttpClientUtil.
 */
@Component
@ConditionalOnProperty(prefix = "app.jira", name = "api-token")
public class JiraClient {

    private static final Logger logger = LoggerFactory.getLogger(JiraClient.class);

    private static final String SEARCH_FIELDS = "key,summary,status,priority,assignee,reporter," +
            "created,updated,resolution,resolutiondate,labels,components,fixVersions,versions," +
            "description,issuetype,project";

    private static final String DETAIL_FIELDS = SEARCH_FIELDS + ",comment";

    private final AppProperties appProperties;
    private final HttpClientUtil httpClientUtil;

    public JiraClient(AppProperties appProperties, HttpClientUtil httpClientUtil) {
        this.appProperties = appProperties;
        this.httpClientUtil = httpClientUtil;
    }

    /**
     * Search issues by JQL query.
     *
     * @param jql        the JQL query string
     * @param maxResults maximum number of results (default 20, max 50)
     * @return raw JSON response string
     */
    public HttpResponse<String> searchIssues(String jql, int maxResults) throws IOException, InterruptedException {
        String url = getBaseUrl() + "/rest/api/3/search/jql";
        String[] fieldsArray = SEARCH_FIELDS.split(",");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fieldsArray.length; i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(fieldsArray[i].trim()).append("\"");
        }
        String jsonBody = String.format(
                "{\"jql\":\"%s\",\"maxResults\":%d,\"fields\":[%s]}",
                jql.replace("\\", "\\\\").replace("\"", "\\\""),
                maxResults,
                sb.toString()
        );

        logger.debug("Jira search: {} body: {}", url, jsonBody);
        return httpClientUtil.sendPost(url, getCredentials(), jsonBody);
    }

    /**
     * Get a single issue by key with full details.
     *
     * @param issueKey the issue key (e.g., "PDF-1234")
     * @return raw JSON response string
     */
    public HttpResponse<String> getIssue(String issueKey) throws IOException, InterruptedException {
        String url = String.format("%s/rest/api/3/issue/%s?fields=%s&expand=renderedFields",
                getBaseUrl(), issueKey, DETAIL_FIELDS);

        logger.debug("Jira get issue: {}", url);
        return httpClientUtil.sendGet(url, getCredentials());
    }

    /**
     * Get available issue types for a project (used to resolve issue type name to ID).
     *
     * @param projectKey the project key (e.g., "WEB")
     * @return raw JSON response string
     */
    public HttpResponse<String> getIssueTypes(String projectKey) throws IOException, InterruptedException {
        String url = String.format("%s/rest/api/3/issue/createmeta/%s/issuetypes",
                getBaseUrl(), projectKey);

        logger.debug("Jira get issue types: {}", url);
        return httpClientUtil.sendGet(url, getCredentials());
    }

    /**
     * Get fields for a project and issue type (createmeta).
     *
     * @param projectKey  the project key
     * @param issueTypeId the issue type ID
     * @return raw JSON response string
     */
    public HttpResponse<String> getCreateFields(String projectKey, String issueTypeId) throws IOException, InterruptedException {
        String url = String.format("%s/rest/api/3/issue/createmeta/%s/issuetypes/%s",
                getBaseUrl(), projectKey, issueTypeId);

        logger.debug("Jira get create fields: {}", url);
        return httpClientUtil.sendGet(url, getCredentials());
    }

    private String getBaseUrl() {
        String baseUrl = appProperties.getJira().getBaseUrl();
        // Strip trailing slash if present
        if (baseUrl != null && baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }

    private String getCredentials() {
        return appProperties.getJira().getEmail() + ":" + appProperties.getJira().getApiToken();
    }
}
