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

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "app")
@Validated
public class AppProperties {

    @Valid
    private ServerConfig server = new ServerConfig();

    private List<Product> products = new ArrayList<>();

    @Valid
    private PathsConfig paths = new PathsConfig();

    @Valid
    private IndexingConfig indexing = new IndexingConfig();

    @Valid
    private JiraConfig jira = new JiraConfig();

    @Valid
    private ZendeskConfig zendesk = new ZendeskConfig();

    private Map<String, PiiPattern> piiPatterns = new HashMap<>();

    @Valid
    private ResourcesConfig resources = new ResourcesConfig();

    public ServerConfig getServer() {
        return server;
    }

    public void setServer(ServerConfig server) {
        this.server = server;
    }

    public List<Product> getProducts() {
        return products;
    }

    public void setProducts(List<Product> products) {
        this.products = products;
    }

    public PathsConfig getPaths() {
        return paths;
    }

    public void setPaths(PathsConfig paths) {
        this.paths = paths;
    }

    public IndexingConfig getIndexing() {
        return indexing;
    }

    public void setIndexing(IndexingConfig indexing) {
        this.indexing = indexing;
    }

    public JiraConfig getJira() {
        return jira;
    }

    public void setJira(JiraConfig jira) {
        this.jira = jira;
    }

    public ZendeskConfig getZendesk() {
        return zendesk;
    }

    public void setZendesk(ZendeskConfig zendesk) {
        this.zendesk = zendesk;
    }

    public Map<String, PiiPattern> getPiiPatterns() {
        return piiPatterns;
    }

    public void setPiiPatterns(Map<String, PiiPattern> piiPatterns) {
        this.piiPatterns = piiPatterns;
    }

    public ResourcesConfig getResources() {
        return resources;
    }

    public void setResources(ResourcesConfig resources) {
        this.resources = resources;
    }

    // Nested config classes

    public static class ServerConfig {
        @NotBlank
        private String name;
        @NotBlank
        private String version;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getVersion() {
            return version;
        }

        public void setVersion(String version) {
            this.version = version;
        }
    }

    public static class Product {
        @NotBlank
        private String name;

        @Deprecated
        private String tag;

        private List<String> tags = new ArrayList<>();

        private String catalogAppPath;

        @Valid
        private ProductPaths paths;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        @Deprecated
        public String getTag() {
            return tag;
        }

        @Deprecated
        public void setTag(String tag) {
            this.tag = tag;
        }

        public List<String> getTags() {
            return tags;
        }

        public void setTags(List<String> tags) {
            this.tags = tags;
        }

        public List<String> getEffectiveTags() {
            if (tags != null && !tags.isEmpty()) {
                return tags;
            }
            if (tag != null && !tag.isBlank()) {
                return List.of(tag);
            }
            return List.of();
        }

        public String getCatalogAppPath() {
            return catalogAppPath;
        }

        public void setCatalogAppPath(String catalogAppPath) {
            this.catalogAppPath = catalogAppPath;
        }

        public ProductPaths getPaths() {
            return paths;
        }

        public void setPaths(ProductPaths paths) {
            this.paths = paths;
        }
    }

    public static class ProductPaths {
        private String guides;
        private List<String> extraGuides = new ArrayList<>();
        private String source;
        private String samples;
        private String knownIssues;

        public String getGuides() {
            return guides;
        }

        public void setGuides(String guides) {
            this.guides = guides;
        }

        public List<String> getExtraGuides() {
            return extraGuides;
        }

        public void setExtraGuides(List<String> extraGuides) {
            this.extraGuides = extraGuides;
        }

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        public String getSamples() {
            return samples;
        }

        public void setSamples(String samples) {
            this.samples = samples;
        }

        public String getKnownIssues() {
            return knownIssues;
        }

        public void setKnownIssues(String knownIssues) {
            this.knownIssues = knownIssues;
        }
    }

    public static class PathsConfig {
        @NotBlank
        private String luceneIndex;

        public String getLuceneIndex() {
            return luceneIndex;
        }

        public void setLuceneIndex(String luceneIndex) {
            this.luceneIndex = luceneIndex;
        }
    }

    public static class IndexingConfig {
        private List<String> guideExtensions = new ArrayList<>();
        private List<String> sourceExtensions = new ArrayList<>();
        private List<String> knownIssueExtensions = new ArrayList<>();
        private List<String> sampleExtensions = new ArrayList<>();

        public List<String> getGuideExtensions() {
            return guideExtensions;
        }

        public void setGuideExtensions(List<String> guideExtensions) {
            this.guideExtensions = guideExtensions;
        }

        public List<String> getSourceExtensions() {
            return sourceExtensions;
        }

        public void setSourceExtensions(List<String> sourceExtensions) {
            this.sourceExtensions = sourceExtensions;
        }

        public List<String> getKnownIssueExtensions() {
            return knownIssueExtensions;
        }

        public void setKnownIssueExtensions(List<String> knownIssueExtensions) {
            this.knownIssueExtensions = knownIssueExtensions;
        }

        public List<String> getSampleExtensions() {
            return sampleExtensions;
        }

        public void setSampleExtensions(List<String> sampleExtensions) {
            this.sampleExtensions = sampleExtensions;
        }
    }

    public static class JiraConfig {
        private boolean enabled = false;
        private String baseUrl;
        private String email;
        private String apiToken;

        public boolean isEnabled() {
            return enabled && apiToken != null && !apiToken.isBlank();
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getApiToken() {
            return apiToken;
        }

        public void setApiToken(String apiToken) {
            this.apiToken = apiToken;
        }
    }

    public static class ZendeskConfig {
        private boolean enabled = true;
        private String subdomain;
        private String email;
        private String apiToken;
        private String authMode;
        private OAuthConfig oauth = new OAuthConfig();
        private List<CustomField> customFields = new ArrayList<>();
        private String attachmentDir;
        private String attachmentExtensions;
        private long attachmentMaxSizeBytes;
        private List<String> attachmentAllowedHosts = new ArrayList<>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getSubdomain() {
            return subdomain;
        }

        public void setSubdomain(String subdomain) {
            this.subdomain = subdomain;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getApiToken() {
            return apiToken;
        }

        public void setApiToken(String apiToken) {
            this.apiToken = apiToken;
        }

        public String getAuthMode() {
            return authMode;
        }

        public void setAuthMode(String authMode) {
            this.authMode = authMode;
        }

        public OAuthConfig getOauth() {
            return oauth;
        }

        public void setOauth(OAuthConfig oauth) {
            this.oauth = oauth;
        }

        public List<CustomField> getCustomFields() {
            return customFields;
        }

        public void setCustomFields(List<CustomField> customFields) {
            this.customFields = customFields;
        }

        public String getAttachmentDir() {
            return attachmentDir;
        }

        public void setAttachmentDir(String attachmentDir) {
            this.attachmentDir = attachmentDir;
        }

        public String getAttachmentExtensions() {
            return attachmentExtensions;
        }

        public void setAttachmentExtensions(String attachmentExtensions) {
            this.attachmentExtensions = attachmentExtensions;
        }

        public long getAttachmentMaxSizeBytes() {
            return attachmentMaxSizeBytes;
        }

        public void setAttachmentMaxSizeBytes(long attachmentMaxSizeBytes) {
            this.attachmentMaxSizeBytes = attachmentMaxSizeBytes;
        }

        public List<String> getAttachmentAllowedHosts() {
            return attachmentAllowedHosts;
        }

        public void setAttachmentAllowedHosts(List<String> attachmentAllowedHosts) {
            this.attachmentAllowedHosts = attachmentAllowedHosts;
        }
    }

    public static class OAuthConfig {
        private String clientId;
        private String clientSecret;
        private int redirectPort;
        private String scope;

        public String getClientId() { return clientId; }
        public void setClientId(String clientId) { this.clientId = clientId; }

        public String getClientSecret() { return clientSecret; }
        public void setClientSecret(String clientSecret) { this.clientSecret = clientSecret; }

        public int getRedirectPort() { return redirectPort; }
        public void setRedirectPort(int redirectPort) { this.redirectPort = redirectPort; }

        public String getScope() { return scope; }
        public void setScope(String scope) { this.scope = scope; }
    }

    public static class CustomField {
        private Long id;
        private String name;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    public static class PiiPattern {
        @NotBlank
        private String pattern;
        @NotBlank
        private String replacement;

        public String getPattern() {
            return pattern;
        }

        public void setPattern(String pattern) {
            this.pattern = pattern;
        }

        public String getReplacement() {
            return replacement;
        }

        public void setReplacement(String replacement) {
            this.replacement = replacement;
        }
    }

    public static class ResourcesConfig {
        private String claudeMd;

        public String getClaudeMd() {
            return claudeMd;
        }

        public void setClaudeMd(String claudeMd) {
            this.claudeMd = claudeMd;
        }
    }
}
