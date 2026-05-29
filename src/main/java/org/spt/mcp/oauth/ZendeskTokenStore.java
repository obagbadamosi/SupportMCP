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

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.spt.mcp.model.dto.ZendeskTokens;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

@Component
public class ZendeskTokenStore {

    private static final Logger logger = LoggerFactory.getLogger(ZendeskTokenStore.class);
    private static final Path CONFIG_PATH =
            Path.of(System.getProperty("user.home"), ".support-mcp", "support-mcp-config.json");
    private static final String ZENDESK_KEY = "zendesk";

    private final Gson gson = new Gson();

    public ZendeskTokens load() {
        if (!Files.exists(CONFIG_PATH)) {
            return null;
        }
        try {
            String content = Files.readString(CONFIG_PATH);
            JsonObject root = JsonParser.parseString(content).getAsJsonObject();
            if (!root.has(ZENDESK_KEY) || root.get(ZENDESK_KEY).isJsonNull()) {
                return null;
            }
            return gson.fromJson(root.get(ZENDESK_KEY), ZendeskTokens.class);
        } catch (Exception e) {
            logger.warn("Failed to read Zendesk tokens from {}: {}", CONFIG_PATH, e.getMessage());
            return null;
        }
    }

    public void save(ZendeskTokens tokens) {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());

            JsonObject root = readRootOrEmpty();
            root.add(ZENDESK_KEY, gson.toJsonTree(tokens));

            Files.writeString(CONFIG_PATH, gson.toJson(root),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);

            restrictPermissions(CONFIG_PATH.toFile());
        } catch (IOException e) {
            logger.error("Failed to save Zendesk tokens to {}", CONFIG_PATH, e);
            throw new RuntimeException("Cannot persist Zendesk OAuth tokens", e);
        }
    }

    public void delete() {
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        try {
            JsonObject root = readRootOrEmpty();
            root.remove(ZENDESK_KEY);
            Files.writeString(CONFIG_PATH, gson.toJson(root),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
        } catch (IOException e) {
            logger.warn("Failed to delete Zendesk tokens from {}: {}", CONFIG_PATH, e.getMessage());
        }
    }

    private JsonObject readRootOrEmpty() {
        if (!Files.exists(CONFIG_PATH)) {
            return new JsonObject();
        }
        try {
            String content = Files.readString(CONFIG_PATH);
            return JsonParser.parseString(content).getAsJsonObject();
        } catch (Exception e) {
            logger.warn("Could not parse existing config file, starting fresh: {}", e.getMessage());
            return new JsonObject();
        }
    }

    private void restrictPermissions(File file) {
        file.setReadable(false, false);
        file.setWritable(false, false);
        file.setReadable(true, true);
        file.setWritable(true, true);
    }
}
