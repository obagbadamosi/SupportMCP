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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.spt.mcp.config.AppProperties;
import org.spt.mcp.model.dto.ZendeskTokens;

@Component
public class ZendeskAuthProvider {

    private static final Logger logger = LoggerFactory.getLogger(ZendeskAuthProvider.class);

    public enum AuthMode { BASIC, BEARER, PENDING }

    public record AuthCredential(AuthMode mode, String value) {}

    private final AppProperties appProperties;
    private final ZendeskTokenStore tokenStore;
    private final ZendeskOAuthFlow oauthFlow;

    public ZendeskAuthProvider(AppProperties appProperties,
                               ZendeskTokenStore tokenStore,
                               ZendeskOAuthFlow oauthFlow) {
        this.appProperties = appProperties;
        this.tokenStore = tokenStore;
        this.oauthFlow = oauthFlow;
    }

    public AuthCredential getCredential() {
        AppProperties.ZendeskConfig config = appProperties.getZendesk();
        String authMode = config.getAuthMode();

        // Explicit mode override
        if ("oauth".equalsIgnoreCase(authMode)) {
            return oauthCredential(config);
        }
        if ("api-token".equalsIgnoreCase(authMode)) {
            if (config.getApiToken() == null || config.getApiToken().isBlank()) {
                throw new IllegalStateException(
                        "auth-mode is set to 'api-token' but no api-token is configured.");
            }
            return basicCredential(config);
        }

        // Auto-detect
        if (config.getApiToken() != null && !config.getApiToken().isBlank()) {
            return basicCredential(config);
        }

        AppProperties.OAuthConfig oauthConfig = config.getOauth();
        if (oauthConfig == null
                || oauthConfig.getClientId() == null || oauthConfig.getClientId().isBlank()
                || oauthConfig.getClientSecret() == null || oauthConfig.getClientSecret().isBlank()) {
            throw new IllegalStateException(
                    "Zendesk is not configured: set either api-token (Basic Auth) "
                            + "or oauth.client-id + oauth.client-secret (OAuth 2.0) in config.");
        }

        return oauthCredential(config);
    }

    private AuthCredential basicCredential(AppProperties.ZendeskConfig config) {
        return new AuthCredential(AuthMode.BASIC, config.getEmail() + "/token:" + config.getApiToken());
    }

    private AuthCredential oauthCredential(AppProperties.ZendeskConfig config) {
        // 1. Valid cached token
        ZendeskTokens tokens = tokenStore.load();
        if (tokens != null && !tokens.isAccessTokenExpired()) {
            logger.debug("Using cached Zendesk access token");
            return new AuthCredential(AuthMode.BEARER, tokens.getAccessToken());
        }

        // 2. Silently refresh
        if (tokens != null && tokens.hasRefreshToken()) {
            try {
                logger.info("Zendesk access token expired, refreshing...");
                ZendeskTokens refreshed = oauthFlow.refreshToken(tokens.getRefreshToken());
                tokenStore.save(refreshed);
                return new AuthCredential(AuthMode.BEARER, refreshed.getAccessToken());
            } catch (Exception e) {
                logger.warn("Token refresh failed: {}. Will re-authenticate.", e.getMessage());
                tokenStore.delete();
            }
        }

        // 3. No valid token — start flow, return PENDING
        logger.info("No valid Zendesk token. Starting OAuth flow...");
        String message = oauthFlow.startFlow();
        return new AuthCredential(AuthMode.PENDING, message);
    }
}
