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
package io.gravitee.apim.infra.tls_capture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.rest.api.model.InstanceEntity;
import io.gravitee.rest.api.model.InstanceState;
import io.gravitee.rest.api.service.InstanceService;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InstanceGatewayTlsReadinessProviderTest {

    private final InstanceService instanceService = mock(InstanceService.class);
    private final InstanceGatewayTlsReadinessProvider provider = new InstanceGatewayTlsReadinessProvider(instanceService);

    @ParameterizedTest
    @CsvSource({ "1.8.0_412, 8, false", "17.0.12, 17, false", "21.0.5, 21, false", "24.0.1, 24, true", "25.0.5.1, 25, true" })
    void should_assess_jdk_versions_for_native_ml_kem_capability(String javaVersion, int expectedMajor, boolean expectedCapable) {
        assertThat(InstanceGatewayTlsReadinessProvider.parseJavaMajor(javaVersion)).isEqualTo(expectedMajor);

        var capability = InstanceGatewayTlsReadinessProvider.assessPqcCapability(javaVersion, Map.of());
        assertThat(capability.capable()).isEqualTo(expectedCapable);
        assertThat(capability.reason()).contains(javaVersion);
    }

    @Test
    void should_skip_boolean_openssl_properties_and_find_semver_version() {
        var props = new LinkedHashMap<String, String>();
        props.put("http.ssl.openssl", "true");
        props.put("io.netty.handler.ssl.openssl.useTasks", "true");
        props.put("io.netty.handler.ssl.openssl.version", "3.5.1");

        var capability = InstanceGatewayTlsReadinessProvider.assessPqcCapability("21.0.5", props);

        assertThat(capability.capable()).isTrue();
        assertThat(capability.reason()).contains("OpenSSL 3.5.1");

        var oldOpenSslProps = new LinkedHashMap<String, String>();
        oldOpenSslProps.put("http.ssl.openssl", "true");
        oldOpenSslProps.put("openssl.version", "3.4.0");
        assertThat(InstanceGatewayTlsReadinessProvider.assessPqcCapability("21.0.5", oldOpenSslProps).capable()).isFalse();
    }

    @Test
    void should_evaluate_capture_hook_support_and_gateway_flag_and_sort_fleet() {
        var now = Instant.parse("2026-12-11T12:00:00Z");

        var legacyGw = instance("gw-legacy", "b-gw.internal", "4.14.9", InstanceState.STARTED, Map.of("java.version", "21.0.5"), now);
        var disabledFlagGw = instance(
            "gw-flag-off",
            "a-gw.internal",
            "4.15.0",
            InstanceState.STARTED,
            Map.of("java.version", "25.0.5", "tls.capture.enabled", "false"),
            now
        );
        var activeGw = instance(
            "gw-active",
            "a-gw.internal",
            "4.15.0-SNAPSHOT",
            InstanceState.STARTED,
            Map.of("java.version", "25.0.5", "tls.capture.enabled", "true", "os.name", "Linux"),
            now
        );
        var stoppedGw = instance("gw-stopped", "c-gw.internal", "4.15.0", InstanceState.STOPPED, Map.of("java.version", "25.0.5"), now);
        var malformedVersionGw = instance(
            "gw-malformed",
            "d-gw.internal",
            "99999999999999999999.1",
            InstanceState.STARTED,
            Map.of("java.version", "not-a-version"),
            now
        );

        when(instanceService.findAllStarted(any())).thenReturn(List.of(legacyGw, disabledFlagGw, activeGw, stoppedGw, malformedVersionGw));

        var gateways = provider.listGateways("ORG", "DEFAULT", true);

        // Sorted by hostname (case-insensitive) then id.
        assertThat(gateways)
            .extracting(GatewayTlsReadiness::id)
            .containsExactly("gw-active", "gw-flag-off", "gw-legacy", "gw-stopped", "gw-malformed");

        assertThat(gateways.get(0).captureHookActive()).isTrue();
        assertThat(gateways.get(0).pqcCapable()).isTrue();
        assertThat(gateways.get(0).operatingSystem()).isEqualTo("Linux");

        assertThat(gateways.get(1).captureHookActive()).isFalse();
        assertThat(gateways.get(1).pqcCapable()).isTrue();

        assertThat(gateways.get(2).captureHookActive()).isFalse();
        assertThat(gateways.get(2).pqcCapable()).isFalse();

        assertThat(gateways.get(3).captureHookActive()).isFalse();
        assertThat(gateways.get(3).state()).isEqualTo("stopped");

        assertThat(gateways.get(4).captureHookActive()).isFalse();
        assertThat(gateways.get(4).pqcCapable()).isFalse();
    }

    @Test
    void should_propagate_instance_service_failures_instead_of_returning_empty_fleet() {
        when(instanceService.findAllStarted(any())).thenThrow(new TechnicalManagementException("repository unreachable"));

        assertThatThrownBy(() -> provider.listGateways("ORG", "DEFAULT", true))
            .isInstanceOf(TechnicalManagementException.class)
            .hasMessageContaining("repository unreachable");
    }

    private static InstanceEntity instance(
        String id,
        String hostname,
        String version,
        InstanceState state,
        Map<String, String> systemProperties,
        Instant timestamp
    ) {
        var entity = new InstanceEntity();
        entity.setId(id);
        entity.setHostname(hostname);
        entity.setIp("10.0.0.1");
        entity.setVersion(version);
        entity.setState(state);
        entity.setSystemProperties(systemProperties);
        entity.setStartedAt(Date.from(timestamp));
        entity.setLastHeartbeatAt(Date.from(timestamp));
        entity.setTags(List.of("edge"));
        return entity;
    }
}
