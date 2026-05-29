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

package org.spt.mcp.mcp;

import com.google.gson.Gson;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.model.dto.SearchResult;
import org.spt.mcp.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Component
public class McpToolRegistry {

    private static final Logger logger = LoggerFactory.getLogger(McpToolRegistry.class);

    private final GuidesService guidesService;
    private final SourceService sourceService;
    private final KnownIssuesService knownIssuesService;
    private final ZendeskService zendeskService;
    private final IndexService indexService;
    private final SamplesService samplesService;
    private final JiraService jiraService;
    private final Gson gson;

    private final Map<String, Function<Map<String, Object>, String>> toolHandlers;

    public McpToolRegistry(
            GuidesService guidesService,
            SourceService sourceService,
            KnownIssuesService knownIssuesService,
            ZendeskService zendeskService,
            IndexService indexService,
            SamplesService samplesService,
            @Autowired(required = false) JiraService jiraService
    ) {
        this.guidesService = guidesService;
        this.sourceService = sourceService;
        this.knownIssuesService = knownIssuesService;
        this.zendeskService = zendeskService;
        this.indexService = indexService;
        this.samplesService = samplesService;
        this.jiraService = jiraService;
        this.gson = new Gson();

        this.toolHandlers = createToolHandlers();
    }

    private Map<String, Function<Map<String, Object>, String>> createToolHandlers() {
        Map<String, Function<Map<String, Object>, String>> handlers = new HashMap<>();

        handlers.put("think", args -> {
            String thought = (String) args.get("thought");
            return "Recorded thought: " + thought;
        });

        handlers.put("list_products", args -> {
            List<Map<String, Object>> productDetails = new ArrayList<>();
            for (var product : guidesService.listProducts()) {
                Map<String, Object> details = new HashMap<>();
                details.put("name", product.getName());
                details.put("tags", product.getEffectiveTags());
                details.put("catalogAppPath", product.getCatalogAppPath());
                if (product.getPaths() != null) {
                    Map<String, String> paths = new HashMap<>();
                    paths.put("guides", product.getPaths().getGuides());
                    paths.put("source", product.getPaths().getSource());
                    paths.put("samples", product.getPaths().getSamples());
                    paths.put("knownIssues", product.getPaths().getKnownIssues());
                    details.put("paths", paths);
                }
                productDetails.add(details);
            }
            return gson.toJson(productDetails);
        });

        handlers.put("search_guides", args -> {
            String query = (String) args.get("query");
            String product = (String) args.get("product");
            List<SearchResult> results = guidesService.search(query, product);
            return gson.toJson(results);
        });

        handlers.put("get_guide", args -> {
            String filePath = (String) args.get("filePath");
            String product = (String) args.get("product");
            try {
                return guidesService.getGuide(filePath, product);
            } catch (Exception e) {
                return "Error: " + e.getMessage();
            }
        });

        handlers.put("search_source", args -> {
            String query = (String) args.get("query");
            String product = (String) args.get("product");
            String fileType = (String) args.get("fileType");
            List<SearchResult> results = sourceService.search(query, product, fileType);
            return gson.toJson(results);
        });

        handlers.put("get_source_file", args -> {
            String filePath = (String) args.get("filePath");
            String product = (String) args.get("product");
            try {
                return sourceService.getSourceFile(filePath, product);
            } catch (Exception e) {
                return "Error: " + e.getMessage();
            }
        });

        handlers.put("search_known_issues", args -> {
            String query = (String) args.get("query");
            String product = (String) args.get("product");
            List<SearchResult> results = knownIssuesService.search(query, product);
            return gson.toJson(results);
        });

        handlers.put("get_known_issue", args -> {
            String filePath = (String) args.get("filePath");
            String product = (String) args.get("product");
            try {
                return knownIssuesService.getKnownIssue(filePath, product);
            } catch (Exception e) {
                return "Error: " + e.getMessage();
            }
        });

        handlers.put("refresh_index", args -> {
            Map<String, Integer> summary = indexService.refreshIndex();
            return gson.toJson(summary);
        });

        handlers.put("search_tickets", args -> {
            String query = (String) args.get("query");
            List<String> tags = extractTags(args);
            return zendeskService.searchTickets(query, tags);
        });

        handlers.put("get_ticket", args -> {
            String ticketId = (String) args.get("ticketId");
            return zendeskService.getTicket(ticketId);
        });

        handlers.put("find_similar_tickets", args -> {
            String issue = (String) args.get("issue");
            List<String> tags = extractTags(args);
            return zendeskService.findSimilarTickets(issue, tags);
        });

        handlers.put("search_samples", args -> {
            String query = (String) args.get("query");
            String product = (String) args.get("product");
            String fileType = (String) args.get("fileType");
            List<SearchResult> results = samplesService.search(query, product, fileType);
            return gson.toJson(results);
        });

        handlers.put("get_sample_file", args -> {
            String filePath = (String) args.get("filePath");
            String product = (String) args.get("product");
            try {
                return samplesService.getSampleFile(filePath, product);
            } catch (Exception e) {
                return "Error: " + e.getMessage();
            }
        });

        // Jira tools — only functional when JiraService is available
        handlers.put("jira_search_issues", args -> {
            if (jiraService == null) return "Error: Jira integration is not configured";
            String query = (String) args.get("query");
            Integer maxResults = args.get("maxResults") != null ? ((Number) args.get("maxResults")).intValue() : null;
            return jiraService.searchIssues(query, maxResults);
        });

        handlers.put("jira_get_issue", args -> {
            if (jiraService == null) return "Error: Jira integration is not configured";
            String issueKey = (String) args.get("issueKey");
            return jiraService.getIssue(issueKey);
        });

        handlers.put("jira_get_create_fields", args -> {
            if (jiraService == null) return "Error: Jira integration is not configured";
            String projectKey = (String) args.get("projectKey");
            String issueType = (String) args.get("issueType");
            return jiraService.getCreateFields(projectKey, issueType);
        });

        return handlers;
    }

    public SyncToolSpecification[] getToolSpecifications() {
        List<SyncToolSpecification> specs = new ArrayList<>(List.of(
                createThinkTool(),
                createListProductsTool(),
                createSearchGuidesTool(),
                createGetGuideTool(),
                createSearchSourceTool(),
                createGetSourceFileTool(),
                createSearchKnownIssuesTool(),
                createGetKnownIssueTool(),
                createRefreshIndexTool(),
                createSearchTicketsTool(),
                createGetTicketTool(),
                createGetTicketAttachmentsTool(),
                createFindSimilarTicketsTool(),
                createSearchSamplesTool(),
                createGetSampleFileTool()
        ));

        // Jira tools — only registered when JiraService is available
        if (jiraService != null) {
            specs.add(createJiraSearchIssuesTool());
            specs.add(createJiraGetIssueTool());
            specs.add(createJiraGetCreateFieldsTool());
        }

        return specs.toArray(new SyncToolSpecification[0]);
    }

    @SuppressWarnings("unchecked")
    private List<String> extractTags(Map<String, Object> args) {
        Object tagsObj = args.get("tags");
        if (tagsObj instanceof List) {
            return (List<String>) tagsObj;
        }
        String singleTag = (String) args.get("tag");
        if (singleTag != null && !singleTag.isBlank()) {
            return List.of(singleTag);
        }
        return null;
    }

    private SyncToolSpecification wrapHandler(McpSchema.Tool tool, String toolName) {
        return SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = request.arguments();
                    String result = toolHandlers.get(toolName).apply(args);
                    boolean isError = result != null && result.startsWith("Error:");
                    return isError ? createErrorResult(result) : createTextResult(result);
                })
                .build();
    }

    private SyncToolSpecification createThinkTool() {
        var tool = McpSchema.Tool.builder()
                .name("think")
                .description("Use this to plan your investigation approach before calling other tools. Write out your reasoning about what to investigate and in what order. This helps with complex multi-step troubleshooting.")
                .inputSchema(createInputSchema(
                        Map.of("thought", Map.of("type", "string", "description", "Your reasoning about what to investigate and in what order")),
                        List.of("thought")
                ))
                .build();
        return wrapHandler(tool, "think");
    }

    private SyncToolSpecification createListProductsTool() {
        var tool = McpSchema.Tool.builder()
                .name("list_products")
                .description("List all available products with their details including tags and paths for finding examples")
                .inputSchema(createInputSchema(Map.of(), List.of()))
                .build();
        return wrapHandler(tool, "list_products");
    }

    private SyncToolSpecification createSearchGuidesTool() {
        var tool = McpSchema.Tool.builder()
                .name("search_guides")
                .description("Search product documentation using fuzzy matching. Handles typos and partial matches.")
                .inputSchema(createInputSchema(
                        Map.of(
                                "query", Map.of("type", "string", "description", "Search term"),
                                "product", Map.of("type", "string", "description", "Limit to specific product")
                        ),
                        List.of("query")
                ))
                .build();
        return wrapHandler(tool, "search_guides");
    }

    private SyncToolSpecification createGetGuideTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_guide")
                .description("Retrieve full content of a documentation file")
                .inputSchema(createInputSchema(
                        Map.of(
                                "filePath", Map.of("type", "string", "description", "Relative path to guide file"),
                                "product", Map.of("type", "string", "description", "Product name (required)")
                        ),
                        List.of("filePath", "product")
                ))
                .build();
        return wrapHandler(tool, "get_guide");
    }

    private SyncToolSpecification createSearchSourceTool() {
        var tool = McpSchema.Tool.builder()
                .name("search_source")
                .description("Search product source code using fuzzy matching")
                .inputSchema(createInputSchema(
                        Map.of(
                                "query", Map.of("type", "string", "description", "Search term"),
                                "product", Map.of("type", "string", "description", "Limit to specific product"),
                                "fileType", Map.of("type", "string", "description", "File extension filter (e.g., \".java\")")
                        ),
                        List.of("query")
                ))
                .build();
        return wrapHandler(tool, "search_source");
    }

    private SyncToolSpecification createGetSourceFileTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_source_file")
                .description("Retrieve full content of a source code file")
                .inputSchema(createInputSchema(
                        Map.of(
                                "filePath", Map.of("type", "string", "description", "Relative path to source file"),
                                "product", Map.of("type", "string", "description", "Product name (required)")
                        ),
                        List.of("filePath", "product")
                ))
                .build();
        return wrapHandler(tool, "get_source_file");
    }

    private SyncToolSpecification createSearchKnownIssuesTool() {
        var tool = McpSchema.Tool.builder()
                .name("search_known_issues")
                .description("Search known issues and bug reports using fuzzy matching")
                .inputSchema(createInputSchema(
                        Map.of(
                                "query", Map.of("type", "string", "description", "Search term"),
                                "product", Map.of("type", "string", "description", "Limit to specific product")
                        ),
                        List.of("query")
                ))
                .build();
        return wrapHandler(tool, "search_known_issues");
    }

    private SyncToolSpecification createGetKnownIssueTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_known_issue")
                .description("Retrieve full content of a known issue file")
                .inputSchema(createInputSchema(
                        Map.of(
                                "filePath", Map.of("type", "string", "description", "Relative path to known issue file"),
                                "product", Map.of("type", "string", "description", "Product name (required)")
                        ),
                        List.of("filePath", "product")
                ))
                .build();
        return wrapHandler(tool, "get_known_issue");
    }

    private SyncToolSpecification createRefreshIndexTool() {
        var tool = McpSchema.Tool.builder()
                .name("refresh_index")
                .description("Re-index all documentation, source code, and known issues")
                .inputSchema(createInputSchema(Map.of(), List.of()))
                .build();
        return wrapHandler(tool, "refresh_index");
    }

    private SyncToolSpecification createSearchTicketsTool() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("query", Map.of("type", "string", "description", "Search query"));
        properties.put("tag", Map.of("type", "string", "description", "Filter by single Zendesk tag (deprecated, use tags)"));

        Map<String, Object> tagsSchema = new HashMap<>();
        tagsSchema.put("type", "array");
        tagsSchema.put("items", Map.of("type", "string"));
        tagsSchema.put("description", "Filter by multiple Zendesk tags (OR logic)");
        properties.put("tags", tagsSchema);

        var tool = McpSchema.Tool.builder()
                .name("search_tickets")
                .description("Search Zendesk tickets. Supports Zendesk search syntax.")
                .inputSchema(createInputSchemaFromMap(properties, List.of("query")))
                .build();
        return wrapHandler(tool, "search_tickets");
    }

    private SyncToolSpecification createGetTicketTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_ticket")
                .description("Get full ticket details including comments. Attachments are listed with filename and size but not downloaded — call get_ticket_attachments to fetch them. PII automatically redacted.")
                .inputSchema(createInputSchema(
                        Map.of("ticketId", Map.of("type", "string", "description", "Zendesk ticket ID")),
                        List.of("ticketId")
                ))
                .build();
        return wrapHandler(tool, "get_ticket");
    }

    private SyncToolSpecification createGetTicketAttachmentsTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_ticket_attachments")
                .description("Download and return attachments for a ticket. Images are returned inline. Call this after get_ticket when you need to inspect attachment contents.")
                .inputSchema(createInputSchema(
                        Map.of("ticketId", Map.of("type", "string", "description", "Zendesk ticket ID")),
                        List.of("ticketId")
                ))
                .build();

        return SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    String ticketId = (String) request.arguments().get("ticketId");
                    ZendeskService.TicketResult result = zendeskService.getTicketAttachmentsResult(ticketId);

                    boolean isError = result.text() != null && result.text().startsWith("Error");
                    McpSchema.CallToolResult.Builder builder = McpSchema.CallToolResult.builder()
                            .addTextContent(result.text())
                            .isError(isError);

                    for (Path imagePath : result.inlineImages()) {
                        try {
                            byte[] bytes = Files.readAllBytes(imagePath);
                            String base64 = Base64.getEncoder().encodeToString(bytes);
                            String mimeType = inferMimeType(imagePath);
                            builder.addContent(new McpSchema.ImageContent(null, base64, mimeType));
                        } catch (IOException e) {
                            logger.warn("Failed to read inline image: {}", imagePath, e);
                        }
                    }

                    return builder.build();
                })
                .build();
    }

    private String inferMimeType(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        if (name.endsWith(".png"))  return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".gif"))  return "image/gif";
        if (name.endsWith(".webp")) return "image/webp";
        return "image/png";
    }

    private SyncToolSpecification createFindSimilarTicketsTool() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("issue", Map.of("type", "string", "description", "Issue description"));
        properties.put("tag", Map.of("type", "string", "description", "Filter by single Zendesk tag (deprecated, use tags)"));

        Map<String, Object> tagsSchema = new HashMap<>();
        tagsSchema.put("type", "array");
        tagsSchema.put("items", Map.of("type", "string"));
        tagsSchema.put("description", "Filter by multiple Zendesk tags (OR logic)");
        properties.put("tags", tagsSchema);

        var tool = McpSchema.Tool.builder()
                .name("find_similar_tickets")
                .description("Find resolved tickets similar to a given issue")
                .inputSchema(createInputSchemaFromMap(properties, List.of("issue")))
                .build();
        return wrapHandler(tool, "find_similar_tickets");
    }

    private SyncToolSpecification createSearchSamplesTool() {
        var tool = McpSchema.Tool.builder()
                .name("search_samples")
                .description("Search sample/example code using fuzzy matching. Use this to find code examples to share with customers.")
                .inputSchema(createInputSchema(
                        Map.of(
                                "query", Map.of("type", "string", "description", "Search term"),
                                "product", Map.of("type", "string", "description", "Limit to specific product"),
                                "fileType", Map.of("type", "string", "description", "File extension filter (e.g., \".java\")")
                        ),
                        List.of("query")
                ))
                .build();
        return wrapHandler(tool, "search_samples");
    }

    private SyncToolSpecification createGetSampleFileTool() {
        var tool = McpSchema.Tool.builder()
                .name("get_sample_file")
                .description("Retrieve full content of a sample/example code file")
                .inputSchema(createInputSchema(
                        Map.of(
                                "filePath", Map.of("type", "string", "description", "Relative path to sample file"),
                                "product", Map.of("type", "string", "description", "Product name (required)")
                        ),
                        List.of("filePath", "product")
                ))
                .build();
        return wrapHandler(tool, "get_sample_file");
    }

    // --- Jira tools ---

    private SyncToolSpecification createJiraSearchIssuesTool() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("query", Map.of("type", "string", "description", "JQL query string"));

        Map<String, Object> maxResultsSchema = new HashMap<>();
        maxResultsSchema.put("type", "integer");
        maxResultsSchema.put("description", "Maximum number of results (default 20, max 50)");
        properties.put("maxResults", maxResultsSchema);

        var tool = McpSchema.Tool.builder()
                .name("jira_search_issues")
                .description("Search for Jira issues using a JQL query. Intended for finding known bugs or tracked issues related to a customer problem.")
                .inputSchema(createInputSchemaFromMap(properties, List.of("query")))
                .build();
        return wrapHandler(tool, "jira_search_issues");
    }

    private SyncToolSpecification createJiraGetIssueTool() {
        var tool = McpSchema.Tool.builder()
                .name("jira_get_issue")
                .description("Retrieve the full details of a single Jira issue by its key, including description, comments, labels, components, and fix versions.")
                .inputSchema(createInputSchema(
                        Map.of("issueKey", Map.of("type", "string", "description", "Jira issue key (e.g., PDF-1234)")),
                        List.of("issueKey")
                ))
                .build();
        return wrapHandler(tool, "jira_get_issue");
    }

    private SyncToolSpecification createJiraGetCreateFieldsTool() {
        var tool = McpSchema.Tool.builder()
                .name("jira_get_create_fields")
                .description("Retrieve the required and optional fields for creating an issue in a given Jira project and issue type. Useful for understanding a project's configuration and what fields are available.")
                .inputSchema(createInputSchema(
                        Map.of(
                                "projectKey", Map.of("type", "string", "description", "Jira project key (e.g., WEB)"),
                                "issueType", Map.of("type", "string", "description", "Issue type name (default: Bug)")
                        ),
                        List.of("projectKey")
                ))
                .build();
        return wrapHandler(tool, "jira_get_create_fields");
    }

    private McpSchema.JsonSchema createInputSchema(Map<String, Map<String, String>> properties, List<String> required) {
        return new McpSchema.JsonSchema(
                "object",
                (Map) properties,
                required,
                null,
                null,
                null
        );
    }

    private McpSchema.JsonSchema createInputSchemaFromMap(Map<String, Object> properties, List<String> required) {
        return new McpSchema.JsonSchema(
                "object",
                (Map) properties,
                required,
                null,
                null,
                null
        );
    }

    private McpSchema.CallToolResult createTextResult(String text) {
        return McpSchema.CallToolResult.builder()
                .addTextContent(text)
                .isError(false)
                .build();
    }

    private McpSchema.CallToolResult createErrorResult(String errorMessage) {
        return McpSchema.CallToolResult.builder()
                .addTextContent(errorMessage)
                .isError(true)
                .build();
    }
}
