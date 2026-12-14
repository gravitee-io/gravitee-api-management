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
package io.gravitee.apim.infra.domain_service.policy;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.policy.exception.UnexpectedPoliciesException;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.rest.api.model.v4.policy.ApiProtocolType;
import io.gravitee.rest.api.model.v4.policy.FlowPhase;
import io.gravitee.rest.api.model.v4.policy.PolicyPluginEntity;
import io.gravitee.rest.api.service.v4.PolicyPluginService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PolicyValidationDomainServiceTest {

    PolicyPluginService policyPluginService = mock(PolicyPluginService.class);
    PolicyValidationDomainServiceLegacyWrapper service = new PolicyValidationDomainServiceLegacyWrapper(policyPluginService);

    @Nested
    class validatePoliciesFlowPhase {

        @Test
        void should_validate() {
            // Given
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("policy-1")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_PROXY, Set.of(FlowPhase.REQUEST, FlowPhase.RESPONSE)))
                        .build(),
                    PolicyPluginEntity.builder()
                        .id("policy-2")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_PROXY, Set.of(FlowPhase.REQUEST)))
                        .build()
                )
            );
            // When
            service.validatePoliciesFlowPhase(
                List.of("policy-1", "policy-2"),
                ApiType.PROXY,
                io.gravitee.apim.core.plugin.model.FlowPhase.REQUEST
            );
        }

        @Test
        void should_throw_exception_when_a_policy_not_match_api_type() {
            // Given
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("policy-1")
                        .name("Policy 1")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_PROXY, Set.of(FlowPhase.RESPONSE)))
                        .build(),
                    PolicyPluginEntity.builder()
                        .id("policy-2")
                        .name("Policy 2")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_MESSAGE, Set.of(FlowPhase.PUBLISH)))
                        .build()
                )
            );

            // When
            var throwable = Assertions.catchThrowable(() ->
                service.validatePoliciesFlowPhase(
                    List.of("policy-1", "policy-2"),
                    ApiType.PROXY,
                    io.gravitee.apim.core.plugin.model.FlowPhase.RESPONSE
                )
            );

            // Then
            Assertions.assertThat(throwable)
                .isInstanceOf(UnexpectedPoliciesException.class)
                .hasMessage("Unexpected policies [Policy 2] for API type PROXY and phase RESPONSE");
        }

        @Test
        void should_throw_exception_when_a_policies_not_match_execution_phase() {
            // Given
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("policy-1")
                        .name("Policy 1")
                        .flowPhaseCompatibility(
                            Map.of(
                                ApiProtocolType.HTTP_PROXY,
                                Set.of(FlowPhase.REQUEST, FlowPhase.RESPONSE),
                                ApiProtocolType.HTTP_MESSAGE,
                                Set.of(FlowPhase.PUBLISH, FlowPhase.SUBSCRIBE)
                            )
                        )
                        .build(),
                    PolicyPluginEntity.builder()
                        .id("policy-2")
                        .name("Policy 2")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_MESSAGE, Set.of(FlowPhase.PUBLISH)))
                        .build(),
                    PolicyPluginEntity.builder().id("policy-3").name("Policy 3").build()
                )
            );
            // When

            var throwable = Assertions.catchThrowable(() ->
                service.validatePoliciesFlowPhase(
                    List.of("policy-1", "policy-2", "policy-3"),
                    ApiType.MESSAGE,
                    io.gravitee.apim.core.plugin.model.FlowPhase.SUBSCRIBE
                )
            );

            // Then
            Assertions.assertThat(throwable)
                .isInstanceOf(UnexpectedPoliciesException.class)
                .hasMessage("Unexpected policies [Policy 2, Policy 3] for API type MESSAGE and phase SUBSCRIBE");
        }

        @Test
        void should_validate_native_kafka_policy_for_entrypoint_connect_phase() {
            // Given
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("ip-filtering")
                        .name("IP Filtering")
                        .flowPhaseCompatibility(
                            Map.of(
                                ApiProtocolType.NATIVE_KAFKA,
                                Set.of(FlowPhase.ENTRYPOINT_CONNECT, FlowPhase.PUBLISH, FlowPhase.SUBSCRIBE)
                            )
                        )
                        .build()
                )
            );

            // When
            service.validatePoliciesFlowPhase(
                List.of("ip-filtering"),
                ApiType.NATIVE,
                io.gravitee.apim.core.plugin.model.FlowPhase.ENTRYPOINT_CONNECT
            );

            // Then - no exception thrown
        }

        @Test
        void should_throw_exception_when_policy_not_compatible_with_native_kafka_phase() {
            // Given
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("http-only-policy")
                        .name("HTTP Only Policy")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.HTTP_PROXY, Set.of(FlowPhase.REQUEST)))
                        .build(),
                    PolicyPluginEntity.builder()
                        .id("native-policy")
                        .name("Native Policy")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.NATIVE_KAFKA, Set.of(FlowPhase.PUBLISH, FlowPhase.SUBSCRIBE)))
                        .build()
                )
            );

            // When
            var throwable = Assertions.catchThrowable(() ->
                service.validatePoliciesFlowPhase(
                    List.of("http-only-policy", "native-policy"),
                    ApiType.NATIVE,
                    io.gravitee.apim.core.plugin.model.FlowPhase.ENTRYPOINT_CONNECT
                )
            );

            // Then
            Assertions.assertThat(throwable)
                .isInstanceOf(UnexpectedPoliciesException.class)
                .hasMessage("Unexpected policies [HTTP Only Policy, Native Policy] for API type NATIVE and phase ENTRYPOINT_CONNECT");
        }
    }

    @Nested
    class ValidatePoliciesFlowPhaseOfProtocol {

        @Test
        void should_accept_the_policies_declaring_the_phase_and_leave_out_the_unknown_ones() {
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("mqtt-acl")
                        .name("MQTT ACL")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.NATIVE_MQTT, Set.of(FlowPhase.AUTHENTICATED_CONNECT)))
                        .build()
                )
            );

            Assertions.assertThatNoException().isThrownBy(() ->
                service.validatePoliciesFlowPhase(
                    List.of("mqtt-acl", "not-installed"),
                    io.gravitee.apim.core.plugin.model.ApiProtocolType.NATIVE_MQTT,
                    io.gravitee.apim.core.plugin.model.FlowPhase.AUTHENTICATED_CONNECT
                )
            );
        }

        @Test
        void should_refuse_the_policies_not_declaring_the_phase_for_the_protocol() {
            when(policyPluginService.findAll()).thenReturn(
                Set.of(
                    PolicyPluginEntity.builder()
                        .id("ip-filtering")
                        .name("IP Filtering")
                        .flowPhaseCompatibility(
                            Map.of(
                                ApiProtocolType.NATIVE_KAFKA,
                                Set.of(FlowPhase.ENTRYPOINT_CONNECT),
                                ApiProtocolType.NATIVE_MQTT,
                                Set.of(FlowPhase.ENTRYPOINT_CONNECT)
                            )
                        )
                        .build(),
                    PolicyPluginEntity.builder()
                        .id("kafka-acl")
                        .name("Kafka ACL")
                        .flowPhaseCompatibility(Map.of(ApiProtocolType.NATIVE_KAFKA, Set.of(FlowPhase.INTERACT)))
                        .build()
                )
            );

            var throwable = Assertions.catchThrowable(() ->
                service.validatePoliciesFlowPhase(
                    List.of("ip-filtering", "kafka-acl"),
                    io.gravitee.apim.core.plugin.model.ApiProtocolType.NATIVE_MQTT,
                    io.gravitee.apim.core.plugin.model.FlowPhase.AUTHENTICATED_CONNECT
                )
            );

            Assertions.assertThat(throwable)
                .isInstanceOf(UnexpectedPoliciesException.class)
                .hasMessage("Unexpected policies [IP Filtering, Kafka ACL] for protocol NATIVE_MQTT and phase AUTHENTICATED_CONNECT");
        }
    }
}
