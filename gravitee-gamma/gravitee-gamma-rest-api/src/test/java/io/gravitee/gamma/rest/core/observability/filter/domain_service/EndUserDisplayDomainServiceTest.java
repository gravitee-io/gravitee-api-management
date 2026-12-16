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
package io.gravitee.gamma.rest.core.observability.filter.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.gamma.rest.core.observability.filter.exception.UnsupportedObservabilityFilterException;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EndUserDisplayDomainServiceTest {

    private static final String DISPLAYING_ORG = "org-displaying";

    private final EndUserDisplayDomainService service = new EndUserDisplayDomainService(DISPLAYING_ORG::equals);

    @Test
    void should_refuse_the_end_user_field_when_the_organization_does_not_display_it() {
        assertThatThrownBy(() -> service.requireDisplayedIfNamed("org-hiding", Stream.of("API", "USER")))
            .isInstanceOfSatisfying(UnsupportedObservabilityFilterException.class, exception ->
                assertThat(exception.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
            )
            .hasMessageContaining("USER");
    }

    @Test
    void should_refuse_the_kafka_principal_naming_it_when_the_organization_does_not_display_the_end_user() {
        assertThatThrownBy(() -> service.requireDisplayedIfNamed("org-hiding", Stream.of("API", "NATIVE_PRINCIPAL")))
            .isInstanceOfSatisfying(UnsupportedObservabilityFilterException.class, exception ->
                assertThat(exception.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
            )
            .hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'");
    }

    @Test
    void should_refuse_the_kafka_principal_named_as_its_additional_metric_when_the_organization_does_not_display_the_end_user() {
        // The additional metric holding the principal reaches the same stored values as NATIVE_PRINCIPAL.
        assertThatThrownBy(() ->
            service.requireDisplayedIfNamed("org-hiding", Stream.of("API", "additional-metrics.keyword_native-kafka_principal"))
        )
            .isInstanceOfSatisfying(UnsupportedObservabilityFilterException.class, exception ->
                assertThat(exception.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
            )
            .hasMessageContaining("additional-metrics.keyword_native-kafka_principal");
    }

    @Test
    void should_accept_other_additional_metrics_when_the_organization_does_not_display_the_end_user() {
        assertThatCode(() ->
            service.requireDisplayedIfNamed("org-hiding", Stream.of("additional-metrics.keyword_native-kafka_client-id"))
        ).doesNotThrowAnyException();
    }

    @Test
    void should_accept_the_end_user_field_when_the_organization_displays_it() {
        assertThatCode(() -> service.requireDisplayedIfNamed(DISPLAYING_ORG, Stream.of("USER"))).doesNotThrowAnyException();
        assertThatCode(() -> service.requireDisplayedIfNamed(DISPLAYING_ORG, Stream.of("NATIVE_PRINCIPAL"))).doesNotThrowAnyException();
    }

    /** The setting is read only when a field names the end user: most analytics and filter requests name none. */
    @Test
    void should_not_read_the_setting_when_no_field_names_the_end_user() {
        var service = new EndUserDisplayDomainService(organizationId -> {
            throw new AssertionError("logging.user.displayed read for " + organizationId);
        });

        assertThatCode(() -> service.requireDisplayedIfNamed("org", Stream.of("API"))).doesNotThrowAnyException();
    }

    @Test
    void should_accept_other_fields_when_the_organization_does_not_display_the_end_user() {
        assertThatCode(() -> service.requireDisplayedIfNamed("org-hiding", Stream.of("API", "CONSUMER_IP"))).doesNotThrowAnyException();
    }
}
