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

import org.spt.mcp.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class PiiRedactor {

    private final List<CompiledPattern> patterns = new ArrayList<>();

    public PiiRedactor(AppProperties appProperties) {
        appProperties.getPiiPatterns().forEach((name, patternConfig) -> {
            addPattern(name, patternConfig.getPattern(), patternConfig.getReplacement());
        });
    }

    public void addPattern(String name, String regex, String replacement) {
        patterns.add(new CompiledPattern(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE), replacement));
    }

    public String redact(String text) {
        if (text == null) {
            return "";
        }
        String result = text;
        for (CompiledPattern cp : patterns) {
            result = cp.pattern().matcher(result).replaceAll(cp.replacement());
        }
        return result;
    }

    private record CompiledPattern(String name, Pattern pattern, String replacement) {}
}
