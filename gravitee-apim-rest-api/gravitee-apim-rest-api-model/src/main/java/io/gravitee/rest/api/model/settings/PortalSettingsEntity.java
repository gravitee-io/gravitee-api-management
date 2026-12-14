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
package io.gravitee.rest.api.model.settings;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.gravitee.rest.api.model.annotations.ParameterKey;
import io.gravitee.rest.api.model.parameters.Key;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Getter
@Setter
public class PortalSettingsEntity extends AbstractCommonSettingsEntity {

    private Analytics analytics;
    private Api api;
    private ApiProduct apiProduct;
    private ApiScore apiScore;
    private ApiQualityMetrics apiQualityMetrics;
    private ApiReview apiReview;
    private PortalApplicationSettings application;
    private PortalAuthentication authentication;
    private Company company;
    private PortalCors cors;
    private Documentation documentation;
    private OpenAPIDocViewer openAPIDocViewer;
    private PlanSettings plan;
    private Logging logging;

    @Valid
    private Portal portal;

    @Valid
    private PortalNext portalNext;

    @Schema(description = "Select Next (true) or Classic (false) at the main URL. Omit or send null to keep the saved preference.")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonDeserialize(using = RootPreferenceDeserializer.class)
    private Boolean portalNextDefaultAtRoot;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @Schema(
        description = "No environment preference is stored. The deployment default applies when Next access is enabled.",
        accessMode = Schema.AccessMode.READ_ONLY
    )
    public boolean getPortalNextDefaultAtRootInherited() {
        return portalNextDefaultAtRoot == null;
    }

    public static class RootPreferenceDeserializer extends JsonDeserializer<Boolean> {

        @Override
        public Boolean deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.currentToken().isBoolean()) {
                return parser.getBooleanValue();
            }
            return context.reportInputMismatch(Boolean.class, "portalNextDefaultAtRoot must be a boolean or null");
        }
    }

    private PortalReCaptcha reCaptcha;
    private PortalScheduler scheduler;
    private Dashboards dashboards;
    private KafkaPortRouting kafkaPortRouting;

    public PortalSettingsEntity() {
        super();
        analytics = new Analytics();
        api = new Api();
        apiProduct = new ApiProduct();
        apiScore = new ApiScore();
        apiQualityMetrics = new ApiQualityMetrics();
        apiReview = new ApiReview();
        application = new PortalApplicationSettings();
        authentication = new PortalAuthentication();
        company = new Company();
        cors = new PortalCors();
        documentation = new Documentation();
        openAPIDocViewer = new OpenAPIDocViewer();
        plan = new PlanSettings();
        portal = new Portal();
        portalNext = new PortalNext();
        reCaptcha = new PortalReCaptcha();
        scheduler = new PortalScheduler();
        dashboards = new Dashboards();
        kafkaPortRouting = new KafkaPortRouting();
        logging = new Logging();
    }

    // Classes
    @JsonIgnoreProperties(ignoreUnknown = true)
    @Getter
    @Setter
    public static class PortalCors {

        @ParameterKey(Key.PORTAL_HTTP_CORS_ALLOW_ORIGIN)
        private List<String> allowOrigin;

        @ParameterKey(Key.PORTAL_HTTP_CORS_ALLOW_HEADERS)
        private List<String> allowHeaders;

        @ParameterKey(Key.PORTAL_HTTP_CORS_ALLOW_METHODS)
        private List<String> allowMethods;

        @ParameterKey(Key.PORTAL_HTTP_CORS_EXPOSED_HEADERS)
        private List<String> exposedHeaders;

        @ParameterKey(Key.PORTAL_HTTP_CORS_MAX_AGE)
        private Integer maxAge;
    }
}
