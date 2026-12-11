/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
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
package io.gravitee.rest.api.model.application;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
@Builder(toBuilder = true)
public class ApplicationSettings {

    @JsonProperty("app")
    private SimpleApplicationSettings app;

    @JsonProperty("oauth")
    private OAuthClientSettings oauth;

    @JsonProperty("agent")
    private AgentSettings agent;

    @JsonProperty("tls")
    private TlsSettings tls;

    public ApplicationSettings(SimpleApplicationSettings simpleApplicationSettings, OAuthClientSettings oauth) {
        this.app = simpleApplicationSettings;
        this.oauth = oauth;
        this.tls = null;
    }

    public void clearClientSecret() {
        if (oauth != null) {
            oauth.setClientSecret(null);
        }
    }

    public String clientIdFor(String type) {
        if ("AGENT".equals(type)) {
            return agent == null ? null : agent.getClientId();
        }
        if ("SIMPLE".equals(type)) {
            return app == null ? null : app.getClientId();
        }
        return oauth == null ? null : oauth.getClientId();
    }
}
