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

package org.spt.mcp.core;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.FSDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Component
public class LuceneIndexer {

    private static final Logger logger = LoggerFactory.getLogger(LuceneIndexer.class);
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private final AppProperties appProperties;
    private final PdfTextExtractor pdfTextExtractor;

    public LuceneIndexer(AppProperties appProperties, PdfTextExtractor pdfTextExtractor) {
        this.appProperties = appProperties;
        this.pdfTextExtractor = pdfTextExtractor;
    }

    public Map<String, Integer> rebuildIndex() {
        Map<String, Integer> counts = new HashMap<>();
        counts.put("guides", 0);
        counts.put("source", 0);
        counts.put("knownIssues", 0);
        counts.put("samples", 0);

        Path indexPath = Path.of(appProperties.getPaths().getLuceneIndex());

        try {
            Files.createDirectories(indexPath);

            try (FSDirectory directory = FSDirectory.open(indexPath);
                 IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig(new StandardAnalyzer()))) {

                writer.deleteAll();

                for (AppProperties.Product product : appProperties.getProducts()) {
                    String productName = product.getName();
                    AppProperties.ProductPaths productPaths = product.getPaths();

                    if (productPaths == null) {
                        logger.warn("No paths configured for product: {}", productName);
                        continue;
                    }

                    if (productPaths.getGuides() != null && !productPaths.getGuides().isBlank()) {
                        int guidesCount = indexProductDirectory(
                                writer, productPaths.getGuides(), "guide",
                                appProperties.getIndexing().getGuideExtensions(), productName);
                        counts.merge("guides", guidesCount, Integer::sum);
                    }

                    if (productPaths.getExtraGuides() != null) {
                        for (String extraPath : productPaths.getExtraGuides()) {
                            if (extraPath != null && !extraPath.isBlank()) {
                                int extraCount = indexProductDirectory(
                                        writer, extraPath, "guide",
                                        appProperties.getIndexing().getGuideExtensions(), productName);
                                counts.merge("guides", extraCount, Integer::sum);
                            }
                        }
                    }

                    if (productPaths.getSource() != null && !productPaths.getSource().isBlank()) {
                        int sourceCount = indexProductDirectory(
                                writer, productPaths.getSource(), "source",
                                appProperties.getIndexing().getSourceExtensions(), productName);
                        counts.merge("source", sourceCount, Integer::sum);
                    }

                    if (productPaths.getKnownIssues() != null && !productPaths.getKnownIssues().isBlank()) {
                        int issuesCount = indexProductDirectory(
                                writer, productPaths.getKnownIssues(), "known-issue",
                                appProperties.getIndexing().getKnownIssueExtensions(), productName);
                        counts.merge("knownIssues", issuesCount, Integer::sum);
                    }

                    if (productPaths.getSamples() != null && !productPaths.getSamples().isBlank()) {
                        int samplesCount = indexProductDirectory(
                                writer, productPaths.getSamples(), "sample",
                                appProperties.getIndexing().getSampleExtensions(), productName);
                        counts.merge("samples", samplesCount, Integer::sum);
                    }

                    logger.info("Indexed product '{}': guides={}, source={}, knownIssues={}, samples={}",
                            productName, productPaths.getGuides(), productPaths.getSource(),
                            productPaths.getKnownIssues(), productPaths.getSamples());
                }

                writer.commit();
            }
        } catch (IOException e) {
            logger.error("Failed to rebuild index", e);
        }

        return counts;
    }

    private int indexProductDirectory(IndexWriter writer, String basePath, String type,
                                       List<String> extensions, String productName) {
        int count = 0;
        Path base = Path.of(basePath);

        if (!Files.exists(base)) {
            logger.warn("Directory does not exist for product '{}': {}", productName, basePath);
            return 0;
        }

        try (Stream<Path> paths = Files.walk(base)) {
            List<Path> files = paths
                    .filter(Files::isRegularFile)
                    .filter(p -> hasExtension(p, extensions))
                    .toList();

            for (Path file : files) {
                try {
                    String content = extractContent(file);
                    if (content != null && !content.isBlank()) {
                        indexFileWithProduct(writer, file, base, type, content, productName);
                        count++;
                    }
                } catch (Exception e) {
                    logger.warn("Failed to index file: {}", file, e);
                }
            }
        } catch (IOException e) {
            logger.error("Failed to walk directory: {}", basePath, e);
        }

        return count;
    }

    private boolean hasExtension(Path path, List<String> extensions) {
        String fileName = path.getFileName().toString().toLowerCase();
        return extensions.stream().anyMatch(ext -> fileName.endsWith(ext.toLowerCase()));
    }

    private String extractContent(Path file) throws IOException {
        String fileName = file.getFileName().toString().toLowerCase();

        if (fileName.endsWith(".pdf")) {
            return pdfTextExtractor.extractText(file.toFile());
        } else if (fileName.endsWith(".html") || fileName.endsWith(".htm")) {
            String html = Files.readString(file);
            return stripHtmlTags(html);
        } else {
            return Files.readString(file);
        }
    }

    private String stripHtmlTags(String html) {
        Matcher matcher = HTML_TAG_PATTERN.matcher(html);
        return matcher.replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    private void indexFileWithProduct(IndexWriter writer, Path file, Path basePath, String type,
                                       String content, String productName) throws IOException {
        Document doc = new Document();

        String relativePath = basePath.relativize(file).toString();
        String fileName = file.getFileName().toString();
        String extension = getExtension(fileName);

        doc.add(new StringField("path", relativePath, Field.Store.YES));
        doc.add(new StringField("filename", fileName, Field.Store.YES));
        doc.add(new TextField("filename_search", fileName, Field.Store.NO));
        doc.add(new TextField("content", content, Field.Store.YES));
        doc.add(new StringField("type", type, Field.Store.YES));
        doc.add(new StringField("product", productName, Field.Store.YES));
        doc.add(new StringField("extension", extension, Field.Store.YES));

        writer.addDocument(doc);
    }

    private String getExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        return lastDot > 0 ? fileName.substring(lastDot) : "";
    }
}
