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

import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.*;
import org.apache.lucene.search.uhighlight.DefaultPassageFormatter;
import org.apache.lucene.search.uhighlight.UnifiedHighlighter;
import org.apache.lucene.store.FSDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spt.mcp.config.AppProperties;
import org.spt.mcp.model.dto.SearchResult;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class LuceneSearcher {

    private static final Logger logger = LoggerFactory.getLogger(LuceneSearcher.class);
    private static final int MAX_RESULTS = 20;
    private static final int SNIPPET_LENGTH = 200;

    private final AppProperties appProperties;
    private IndexSearcher searcher;
    private IndexReader reader;

    public LuceneSearcher(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public void reloadIndex() {
        closeReader();
        initSearcher();
    }

    private synchronized void initSearcher() {
        if (searcher != null) {
            return;
        }

        Path indexPath = Path.of(appProperties.getPaths().getLuceneIndex());
        try {
            FSDirectory directory = FSDirectory.open(indexPath);
            reader = DirectoryReader.open(directory);
            searcher = new IndexSearcher(reader);
        } catch (IOException e) {
            logger.error("Failed to open index at: {}", indexPath, e);
        }
    }

    private void closeReader() {
        if (reader != null) {
            try {
                reader.close();
                reader = null;
                searcher = null;
            } catch (IOException e) {
                logger.error("Failed to close index reader", e);
            }
        }
    }

    public List<SearchResult> search(String query, String type, String product, String extension) {
        if (searcher == null) {
            initSearcher();
        }

        if (searcher == null) {
            logger.warn("Index not available");
            return List.of();
        }

        List<SearchResult> results = new ArrayList<>();

        try {
            BooleanQuery.Builder queryBuilder = new BooleanQuery.Builder();

            addFuzzyContentQuery(queryBuilder, query);

            if (type != null && !type.isBlank()) {
                queryBuilder.add(new TermQuery(new Term("type", type)), BooleanClause.Occur.MUST);
            }

            if (product != null && !product.isBlank()) {
                queryBuilder.add(new TermQuery(new Term("product", resolveProductName(product))), BooleanClause.Occur.MUST);
            }

            if (extension != null && !extension.isBlank()) {
                queryBuilder.add(new TermQuery(new Term("extension", extension)), BooleanClause.Occur.MUST);
            }

            Query builtQuery = queryBuilder.build();
            TopDocs topDocs = searcher.search(builtQuery, MAX_RESULTS);

            String[] snippets = highlightResults(builtQuery, topDocs);

            for (int i = 0; i < topDocs.scoreDocs.length; i++) {
                ScoreDoc scoreDoc = topDocs.scoreDocs[i];
                Document doc = searcher.storedFields().document(scoreDoc.doc);
                SearchResult result = new SearchResult();
                result.setPath(doc.get("path"));
                result.setFilename(doc.get("filename"));
                result.setType(doc.get("type"));
                result.setProduct(doc.get("product"));
                result.setExtension(doc.get("extension"));
                result.setScore(scoreDoc.score);

                String snippet = (snippets != null && i < snippets.length && snippets[i] != null)
                        ? snippets[i]
                        : createSnippet(doc.get("content"), query);
                result.setSnippet(snippet);

                results.add(result);
            }
        } catch (IOException e) {
            logger.error("Search failed for query: {}", query, e);
        }

        return results;
    }

    private String[] highlightResults(Query query, TopDocs topDocs) {
        try {
            UnifiedHighlighter highlighter = UnifiedHighlighter.builder(searcher, new StandardAnalyzer())
                    .withFormatter(new DefaultPassageFormatter("", "", "... ", false))
                    .withMaxLength(100_000)
                    .build();
            return highlighter.highlight("content", query, topDocs, 1);
        } catch (IOException e) {
            logger.warn("Highlighting failed, using fallback snippets", e);
            return null;
        }
    }

    // TODO: This resolver is a search-time safety net only. The proper place to
    //       resolve product is at ticket render time using the Zendesk Platform
    //       custom field — i.e. a deterministic "platform -> product" mapping
    //       injected into get_ticket output so the model never has to guess.
    //       Track as a follow-up: rename the YAML `tags:` field to `platforms:`,
    //       add findProductByPlatform on AppProperties, and emit a `Product:`
    //       line from ZendeskService.getTicket. This method becomes a thin
    //       fallback once that lands.
    private String resolveProductName(String input) {
        if (input == null || input.isBlank()) {
            return input;
        }
        String trimmed = input.trim();

        for (AppProperties.Product p : appProperties.getProducts()) {
            if (p.getName().equalsIgnoreCase(trimmed)) {
                return p.getName();
            }
        }
        for (AppProperties.Product p : appProperties.getProducts()) {
            for (String tag : p.getEffectiveTags()) {
                if (tag.equalsIgnoreCase(trimmed)) {
                    logger.debug("Resolved product '{}' -> '{}'", trimmed, p.getName());
                    return p.getName();
                }
            }
        }
        return trimmed;
    }

    private void addFuzzyContentQuery(BooleanQuery.Builder builder, String query) {
        if (query == null || query.isBlank()) {
            return;
        }

        List<String> terms = analyzeQuery(query);
        if (terms.isEmpty()) {
            return;
        }

        BooleanQuery.Builder contentQuery = new BooleanQuery.Builder();

        for (String term : terms) {
            BooleanQuery.Builder termQuery = new BooleanQuery.Builder();

            int maxEdits = term.length() <= 2 ? 0 : (term.length() <= 5 ? 1 : 2);
            termQuery.add(new FuzzyQuery(new Term("content", term), maxEdits), BooleanClause.Occur.SHOULD);
            termQuery.add(new PrefixQuery(new Term("content", term)), BooleanClause.Occur.SHOULD);

            BoostQuery exactMatch = new BoostQuery(new TermQuery(new Term("content", term)), 2.0f);
            termQuery.add(exactMatch, BooleanClause.Occur.SHOULD);

            int filenameMaxEdits = term.length() <= 2 ? 0 : (term.length() <= 5 ? 1 : 2);
            BoostQuery filenameMatch = new BoostQuery(new FuzzyQuery(new Term("filename_search", term), filenameMaxEdits), 3.0f);
            termQuery.add(filenameMatch, BooleanClause.Occur.SHOULD);

            contentQuery.add(termQuery.build(), BooleanClause.Occur.SHOULD);
        }

        int minShouldMatch = Math.max(1, (int) (terms.size() * 0.75));
        contentQuery.setMinimumNumberShouldMatch(minShouldMatch);

        builder.add(contentQuery.build(), BooleanClause.Occur.MUST);
    }

    private List<String> analyzeQuery(String query) {
        List<String> tokens = new ArrayList<>();
        try (StandardAnalyzer analyzer = new StandardAnalyzer();
             TokenStream stream = analyzer.tokenStream("content", query)) {
            CharTermAttribute attr = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                tokens.add(attr.toString());
            }
            stream.end();
        } catch (IOException e) {
            logger.warn("Analyzer failed, falling back to whitespace split", e);
            for (String term : query.toLowerCase().split("\\s+")) {
                if (!term.isBlank()) tokens.add(term);
            }
        }
        return tokens;
    }

    private String createSnippet(String content, String query) {
        if (content == null || content.isBlank()) {
            return "";
        }

        String lowerContent = content.toLowerCase();
        String lowerQuery = query != null ? query.toLowerCase() : "";

        int position = 0;
        if (!lowerQuery.isBlank()) {
            String[] terms = lowerQuery.split("\\s+");
            for (String term : terms) {
                int pos = lowerContent.indexOf(term);
                if (pos >= 0) {
                    position = pos;
                    break;
                }
            }
        }

        int start = Math.max(0, position - SNIPPET_LENGTH / 2);
        int end = Math.min(content.length(), start + SNIPPET_LENGTH);

        if (start > 0) {
            start = content.indexOf(' ', start);
            if (start < 0) start = 0;
        }

        if (end < content.length()) {
            int lastSpace = content.lastIndexOf(' ', end);
            if (lastSpace > start) end = lastSpace;
        }

        String snippet = content.substring(start, end).trim();

        if (start > 0) {
            snippet = "..." + snippet;
        }
        if (end < content.length()) {
            snippet = snippet + "...";
        }

        return snippet;
    }
}
