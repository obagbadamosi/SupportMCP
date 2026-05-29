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

package org.spt.mcp.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Reloads {@link AppProperties} from disk at runtime without requiring a server restart.
 * Called by {@code refresh_index} so that newly added products in application-local.yaml
 * are picked up immediately.
 *
 * <p>Search order for each YAML file (first hit wins):
 * <ol>
 *   <li>{@code config/<filename>} — standard Spring Boot external config subdirectory</li>
 *   <li>{@code <filename>} — working directory root</li>
 *   <li>{@code src/main/resources/<filename>} — dev convenience (project root working dir)</li>
 * </ol>
 */
@Component
public class ConfigReloader {

    private static final Logger logger = LoggerFactory.getLogger(ConfigReloader.class);

    /** Prefix used when naming reloaded property sources to avoid collisions with startup sources. */
    private static final String RELOADED_PREFIX = "reloaded:";

    private static final List<String> YAML_FILES = List.of(
            "application-local.yaml",
            "application.yaml"
    );

    private static final List<String> SEARCH_DIRS = List.of(
            "config",
            ".",
            "src/main/resources"
    );

    private final AppProperties appProperties;
    private final ConfigurableEnvironment environment;

    public ConfigReloader(AppProperties appProperties, ConfigurableEnvironment environment) {
        this.appProperties = appProperties;
        this.environment = environment;
    }

    /**
     * Reloads config files from disk into the Spring {@link ConfigurableEnvironment},
     * then re-binds {@link AppProperties} so the changes take effect immediately.
     */
    public void reload() {
        boolean anyReloaded = false;
        for (String filename : YAML_FILES) {
            anyReloaded |= reloadYamlFile(filename);
        }

        if (anyReloaded) {
            rebindProperties();
        } else {
            logger.warn("No config files found on disk — AppProperties not updated");
        }
    }

    /**
     * Searches known filesystem locations for the given YAML filename. On the first hit,
     * loads it into the environment (replacing any previously reloaded source with the same name)
     * and returns {@code true}.
     */
    private boolean reloadYamlFile(String filename) {
        for (String dir : SEARCH_DIRS) {
            Path candidate = Path.of(dir, filename);
            if (!Files.exists(candidate)) {
                continue;
            }

            try {
                YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
                List<PropertySource<?>> sources = loader.load(
                        RELOADED_PREFIX + filename,
                        new FileSystemResource(candidate)
                );

                // Remove any previously reloaded source for this file to prevent duplicates
                // across repeated refresh_index calls.
                sources.forEach(s -> {
                    if (environment.getPropertySources().contains(s.getName())) {
                        environment.getPropertySources().remove(s.getName());
                    }
                });

                // Add at the front so these values override the classpath originals.
                // Iterate in reverse so that document[0] ends up at position 0 (highest priority).
                for (int i = sources.size() - 1; i >= 0; i--) {
                    environment.getPropertySources().addFirst(sources.get(i));
                }

                logger.info("Reloaded config from: {}", candidate.toAbsolutePath());
                return true;

            } catch (IOException e) {
                logger.warn("Failed to reload config from {}: {}", candidate.toAbsolutePath(), e.getMessage());
            }
        }

        logger.debug("Config file not found on disk, skipping: {}", filename);
        return false;
    }

    /**
     * Re-binds the {@code app.*} property namespace to a fresh {@link AppProperties} instance
     * and copies the updated fields onto the existing singleton bean so all other components
     * see the new values immediately.
     */
    private void rebindProperties() {
        AppProperties fresh = Binder.get(environment)
                .bind("app", AppProperties.class)
                .orElseThrow(() -> new IllegalStateException("Failed to rebind app properties after config reload"));

        appProperties.setProducts(fresh.getProducts());
        appProperties.setPaths(fresh.getPaths());
        appProperties.setIndexing(fresh.getIndexing());

        logger.info("AppProperties reloaded — {} product(s) now configured",
                appProperties.getProducts().size());
    }
}
