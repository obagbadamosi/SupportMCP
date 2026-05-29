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
import org.spt.mcp.core.PdfTextExtractor;
import org.spt.mcp.model.dto.SearchResult;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Service
public class GuidesService {

    private final LuceneSearcher searcher;
    private final AppProperties appProperties;
    private final PdfTextExtractor pdfTextExtractor;

    public GuidesService(LuceneSearcher searcher, AppProperties appProperties, PdfTextExtractor pdfTextExtractor) {
        this.searcher = searcher;
        this.appProperties = appProperties;
        this.pdfTextExtractor = pdfTextExtractor;
    }

    public List<SearchResult> search(String query, String product) {
        return searcher.search(query, "guide", product, null);
    }

    public String getGuide(String filePath, String product) throws IOException {
        for (Path basePath : getBasePaths(product)) {
            Path fullPath = basePath.resolve(filePath).normalize();
            if (!fullPath.startsWith(basePath)) {
                continue;
            }
            if (Files.exists(fullPath)) {
                return readFile(fullPath);
            }
        }
        throw new IOException("File not found: " + filePath);
    }

    private String readFile(Path path) throws IOException {
        if (path.getFileName().toString().toLowerCase().endsWith(".pdf")) {
            return pdfTextExtractor.extractText(path.toFile());
        }
        return Files.readString(path);
    }

    private List<Path> getBasePaths(String product) throws IOException {
        if (product == null || product.isBlank()) {
            throw new IOException("Product name is required to retrieve guide files");
        }

        for (AppProperties.Product p : appProperties.getProducts()) {
            if (p.getName().equalsIgnoreCase(product)) {
                AppProperties.ProductPaths paths = p.getPaths();
                if (paths == null) {
                    throw new IOException("No paths configured for product: " + product);
                }

                List<Path> result = new ArrayList<>();
                if (paths.getGuides() != null && !paths.getGuides().isBlank()) {
                    result.add(Path.of(paths.getGuides()));
                }
                if (paths.getExtraGuides() != null) {
                    for (String eg : paths.getExtraGuides()) {
                        if (eg != null && !eg.isBlank()) {
                            result.add(Path.of(eg));
                        }
                    }
                }

                if (result.isEmpty()) {
                    throw new IOException("No guides path configured for product: " + product);
                }
                return result;
            }
        }
        throw new IOException("Product not found: " + product);
    }

    public List<AppProperties.Product> listProducts() {
        return appProperties.getProducts();
    }
}
