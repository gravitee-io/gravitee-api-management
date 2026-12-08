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
package io.gravitee.apim.core.analytics_engine.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.model.EndUserField;
import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.MetricSpec;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;

/**
 * Whether an organization shows the end user of a call, the identity a JWT or OAuth2 plan reports as {@code user}: the
 * organization setting {@code logging.user.displayed}, off by default, that the Console logs already honour. While it is off,
 * a request naming an end-user field ({@link FilterSpec.Name#isEndUser()}: {@code USER}, and {@code NATIVE_PRINCIPAL} for
 * the authenticated principal of a native Kafka connection) is refused, the catalogs leave those fields out and the
 * additional metrics of a connection lose the principal.
 *
 * @author GraviteeSource Team
 */
@DomainService
@RequiredArgsConstructor
public class EndUserDisplaySettingDomainService {

    private final ParametersQueryService parametersQueryService;

    public boolean isDisplayed(String organizationId) {
        return parametersQueryService.findAsBoolean(
            Key.LOGGING_USER_DISPLAYED,
            new ParameterContext(null, organizationId, ParameterReferenceType.ORGANIZATION)
        );
    }

    /** @param named the end-user field the request names, quoted by the refusal */
    public void requireDisplayed(String organizationId, FilterSpec.Name named) {
        if (!isDisplayed(organizationId)) {
            throw InvalidQueryException.forEndUserNotDisplayed(named.name());
        }
    }

    /** Refuses the request if it names an end-user field while the organization hides it; reads the setting only then. */
    public void requireDisplayedIfNamed(String organizationId, Optional<FilterSpec.Name> named) {
        named.ifPresent(name -> requireDisplayed(organizationId, name));
    }

    public List<FilterSpec> shownFilters(String organizationId, List<FilterSpec> specs) {
        if (isDisplayed(organizationId)) {
            return specs;
        }
        return specs
            .stream()
            .filter(spec -> !spec.name().isEndUser())
            .toList();
    }

    public List<FacetSpec> shownFacets(String organizationId, List<FacetSpec> specs) {
        if (isDisplayed(organizationId)) {
            return specs;
        }
        return specs
            .stream()
            .filter(spec -> !spec.name().isEndUser())
            .toList();
    }

    public List<MetricSpec> shownMetrics(String organizationId, List<MetricSpec> specs) {
        if (isDisplayed(organizationId)) {
            return specs;
        }
        return specs.stream().map(MetricSpec::withoutEndUser).toList();
    }

    /**
     * The additional metrics of a connection as the organization sees them: without the Kafka principal
     * ({@link EndUserField#NATIVE_PRINCIPAL_METRIC}) while it hides the end user. The setting is read once per operator, and
     * only when a map carries the principal; a map losing it is copied, never changed, and a null map stays null.
     */
    public UnaryOperator<Map<String, Object>> additionalMetricsShownTo(String organizationId) {
        return new UnaryOperator<>() {
            private Boolean displayed;

            @Override
            public Map<String, Object> apply(Map<String, Object> additionalMetrics) {
                if (additionalMetrics == null || !additionalMetrics.containsKey(EndUserField.NATIVE_PRINCIPAL_METRIC)) {
                    return additionalMetrics;
                }
                if (displayed == null) {
                    displayed = isDisplayed(organizationId);
                }
                if (displayed) {
                    return additionalMetrics;
                }
                var shown = new LinkedHashMap<>(additionalMetrics);
                shown.remove(EndUserField.NATIVE_PRINCIPAL_METRIC);
                return shown;
            }
        };
    }
}
