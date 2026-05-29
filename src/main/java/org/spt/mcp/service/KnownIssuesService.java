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

import org.spt.mcp.config.AppProperties;
import org.spt.mcp.core.LuceneSearcher;
import org.spt.mcp.model.dto.SearchResult;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Service
public class KnownIssuesService {

    private final LuceneSearcher searcher;
    private final AppProperties appProperties;

    public KnownIssuesService(LuceneSearcher searcher, AppProperties appProperties) {
        this.searcher = searcher;
        this.appProperties = appProperties;
    }

    public List<SearchResult> search(String query, String product) {
        return searcher.search(query, "known-issue", product, null);
    }

    public String getKnownIssue(String filePath, String product) throws IOException {
        Path basePath = getBasePath(product);
        Path fullPath = basePath.resolve(filePath).normalize();

        if (!fullPath.startsWith(basePath)) {
            throw new SecurityException("Invalid file path: path traversal detected");
        }

        if (!Files.exists(fullPath)) {
            throw new IOException("File not found: " + filePath);
        }

        return Files.readString(fullPath);
    }

    private Path getBasePath(String product) throws IOException {
        if (product == null || product.isBlank()) {
            throw new IOException("Product name is required to retrieve known issue files");
        }

        for (AppProperties.Product p : appProperties.getProducts()) {
            if (p.getName().equalsIgnoreCase(product)) {
                AppProperties.ProductPaths paths = p.getPaths();
                if (paths != null && paths.getKnownIssues() != null && !paths.getKnownIssues().isBlank()) {
                    return Path.of(paths.getKnownIssues());
                }
                throw new IOException("No known-issues path configured for product: " + product);
            }
        }
        throw new IOException("Product not found: " + product);
    }
}
