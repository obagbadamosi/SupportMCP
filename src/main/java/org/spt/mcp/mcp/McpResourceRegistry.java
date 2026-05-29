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

import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@Component
public class McpResourceRegistry {

    private static final Logger logger = LoggerFactory.getLogger(McpResourceRegistry.class);

    private static final String CLAUDE_MD_URI = "claude-md://instructions";
    private static final String CLAUDE_MD_NAME = "CLAUDE.md Instructions";
    private static final String CLAUDE_MD_DESCRIPTION =
            "Instructions and guidelines for Claude when working with this codebase. " +
            "Contains rules and context that should be followed in all responses.";
    private static final String CLAUDE_MD_MIME_TYPE = "text/markdown";

    private final AppProperties appProperties;

    public McpResourceRegistry(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public SyncResourceSpecification[] getResourceSpecifications() {
        String claudeMdPath = appProperties.getResources().getClaudeMd();
        if (claudeMdPath == null || claudeMdPath.isBlank()) {
            logger.info("CLAUDE.md path not configured, no resources will be registered");
            return new SyncResourceSpecification[0];
        }

        return new SyncResourceSpecification[]{
                createClaudeMdResource()
        };
    }

    private SyncResourceSpecification createClaudeMdResource() {
        McpSchema.Resource resource = McpSchema.Resource.builder()
                .uri(CLAUDE_MD_URI)
                .name(CLAUDE_MD_NAME)
                .description(CLAUDE_MD_DESCRIPTION)
                .mimeType(CLAUDE_MD_MIME_TYPE)
                .build();

        return new SyncResourceSpecification(
                resource,
                (exchange, request) -> {
                    String content = readClaudeMdFile();
                    return new McpSchema.ReadResourceResult(
                            List.of(new McpSchema.TextResourceContents(
                                    request.uri(),
                                    CLAUDE_MD_MIME_TYPE,
                                    content
                            ))
                    );
                }
        );
    }

    private String readClaudeMdFile() {
        String configuredPath = appProperties.getResources().getClaudeMd();
        if (configuredPath == null || configuredPath.isBlank()) {
            return "# CLAUDE.md Not Configured\n\nNo path configured for CLAUDE.md.";
        }

        Path filePath = Paths.get(configuredPath).toAbsolutePath().normalize();

        logger.debug("Reading CLAUDE.md from path: {}", filePath);

        try {
            if (!Files.exists(filePath)) {
                logger.warn("CLAUDE.md not found at configured path: {}", filePath);
                return "# CLAUDE.md Not Found\n\n" +
                        "The CLAUDE.md file was not found at the configured path: " + filePath + "\n\n" +
                        "Please ensure the file exists or update the `app.resources.claude-md` configuration.";
            }

            if (!Files.isReadable(filePath)) {
                logger.error("CLAUDE.md exists but is not readable: {}", filePath);
                return "# Error Reading CLAUDE.md\n\n" +
                        "The file exists but cannot be read. Please check file permissions.";
            }

            String content = Files.readString(filePath, StandardCharsets.UTF_8);
            logger.info("Successfully read CLAUDE.md ({} bytes)", content.length());
            return content;

        } catch (IOException e) {
            logger.error("Failed to read CLAUDE.md from {}: {}", filePath, e.getMessage());
            return "# Error Reading CLAUDE.md\n\n" +
                    "An error occurred while reading the file: " + e.getMessage();
        }
    }
}
