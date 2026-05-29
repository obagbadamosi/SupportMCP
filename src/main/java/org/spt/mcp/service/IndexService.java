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

import org.spt.mcp.config.ConfigReloader;
import org.spt.mcp.core.LuceneIndexer;
import org.spt.mcp.core.LuceneSearcher;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class IndexService {

    private final LuceneIndexer indexer;
    private final LuceneSearcher searcher;
    private final ConfigReloader configReloader;

    public IndexService(LuceneIndexer indexer, LuceneSearcher searcher, ConfigReloader configReloader) {
        this.indexer = indexer;
        this.searcher = searcher;
        this.configReloader = configReloader;
    }

    public Map<String, Integer> refreshIndex() {
        configReloader.reload();
        Map<String, Integer> summary = indexer.rebuildIndex();
        searcher.reloadIndex();
        return summary;
    }
}
