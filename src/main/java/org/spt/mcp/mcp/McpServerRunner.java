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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.jackson.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.config.AppProperties;
import org.springframework.stereotype.Component;

@Component
public class McpServerRunner {

    private static final Logger logger = LoggerFactory.getLogger(McpServerRunner.class);

    private final McpToolRegistry toolRegistry;
    private final McpResourceRegistry resourceRegistry;
    private final AppProperties appProperties;

    public McpServerRunner(McpToolRegistry toolRegistry, McpResourceRegistry resourceRegistry, AppProperties appProperties) {
        this.toolRegistry = toolRegistry;
        this.resourceRegistry = resourceRegistry;
        this.appProperties = appProperties;
    }

    public void run() {
        logger.info("Building MCP Server in stdio mode...");

        ObjectMapper objectMapper = new ObjectMapper();
        JacksonMcpJsonMapper jsonMapper = new JacksonMcpJsonMapper(objectMapper);
        StdioServerTransportProvider transport = new StdioServerTransportProvider(jsonMapper);

        McpSyncServer server = McpServer.sync(transport)
                .serverInfo(
                        appProperties.getServer().getName(),
                        appProperties.getServer().getVersion()
                )
                .capabilities(McpSchema.ServerCapabilities.builder()
                        .tools(false)
                        .resources(false, false)
                        .build())
                .tools(toolRegistry.getToolSpecifications())
                .resources(resourceRegistry.getResourceSpecifications())
                .build();

        logger.info("MCP Server built with {} tools and {} resources",
                server.listTools().size(),
                server.listResources().size());

        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            logger.info("MCP Server interrupted, shutting down");
            Thread.currentThread().interrupt();
        } finally {
            server.closeGracefully();
        }
    }
}
