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
package io.gravitee.apim.core.flow.domain_service;

import static inmemory.EntrypointPluginQueryServiceInMemory.SSE_CONNECTOR_ID;
import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiFixtures;
import inmemory.EntrypointPluginQueryServiceInMemory;
import io.gravitee.apim.core.api.exception.NativeApiWithMultipleFlowsException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService.NativeFlowLevel;
import io.gravitee.apim.core.flow.exception.InvalidFlowException;
import io.gravitee.apim.core.plugin.model.ApiProtocolType;
import io.gravitee.apim.core.plugin.model.FlowPhase;
import io.gravitee.apim.core.plugin.query_service.EntrypointPluginQueryService;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.policy.exception.UnexpectedPoliciesException;
import io.gravitee.definition.model.flow.Operator;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.ChannelSelector;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.assertj.core.api.Condition;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

public class FlowValidationDomainServiceTest {

    PolicyValidationDomainService policyValidationDomainService;
    EntrypointPluginQueryService entrypointPluginQueryService = new EntrypointPluginQueryServiceInMemory();
    FlowValidationDomainService service;

    @BeforeEach
    void setUp() {
        policyValidationDomainService = mock(PolicyValidationDomainService.class);
        lenient()
            .when(policyValidationDomainService.validateAndSanitizeConfiguration(any(), any()))
            .thenAnswer(invocation -> invocation.getArgument(1));

        service = new FlowValidationDomainService(policyValidationDomainService, entrypointPluginQueryService);
    }

    @Nested
    class ValidateAndSanitizeHttpV4 {

        @Test
        void should_accept_empty_flows() {
            Flow flow = new Flow();

            var result = service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow));

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_reject_http_selector_with_null_path_operator() {
            HttpSelector selector = new HttpSelector();
            selector.setPath("/calls");
            selector.setPathOperator(null);
            var flow = Flow.builder().name("plan-flow").selectors(List.of(selector)).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable).isInstanceOf(InvalidFlowException.class);
        }

        @Test
        public void should_reject_http_selector_with_null_path_operator_when_flow_has_no_name() {
            HttpSelector selector = new HttpSelector();
            selector.setPath("/calls");
            selector.setPathOperator(null);
            var flow = Flow.builder().selectors(List.of(selector)).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable).isInstanceOf(InvalidFlowException.class);
        }

        @Test
        public void should_reject_http_selector_with_equals_operator_and_wildcard_path() {
            var flow = Flow.builder()
                .name("wildcard-flow")
                .selectors(List.of(HttpSelector.builder().path("/**").pathOperator(Operator.EQUALS).build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [wildcard-flow] contains an HTTP selector with an invalid wildcard path")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "wildcard-flow"), entry("path", "/**"));
        }

        @Test
        public void should_reject_http_selector_with_starts_with_operator_and_wildcard_path() {
            var flow = Flow.builder()
                .name("wildcard-flow")
                .selectors(List.of(HttpSelector.builder().path("/**").pathOperator(Operator.STARTS_WITH).build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [wildcard-flow] contains an HTTP selector with an invalid wildcard path");
        }

        @Test
        public void should_accept_http_selector_with_single_asterisk_in_path() {
            var flow = Flow.builder()
                .selectors(List.of(HttpSelector.builder().path("/foo*").pathOperator(Operator.EQUALS).build()))
                .build();

            var result = service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow));

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_accept_flow_with_only_selectors() {
            var flow = Flow.builder()
                .selectors(List.of(HttpSelector.builder().path("/").pathOperator(Operator.STARTS_WITH).build()))
                .build();

            var result = service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow));

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_accept_flow_with_only_steps() {
            var flow = Flow.builder().request(List.of(Step.builder().policy("policy").configuration("configuration").build())).build();

            var result = service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow));

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_accept_flow_with_selectors_and_steps() {
            var flow = Flow.builder()
                .selectors(List.of(HttpSelector.builder().path("/").pathOperator(Operator.STARTS_WITH).build()))
                .request(List.of(Step.builder().policy("policy").configuration("configuration").build()))
                .build();

            var flows = service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow));

            assertThat(flows).hasSize(1).containsExactly(flow);
        }

        @ParameterizedTest
        @EnumSource(value = ApiType.class, names = { "PROXY", "LLM_PROXY", "A2A_PROXY" })
        public void should_accept_flow_with_selectors_and_steps_for_http_based_proxy_api(ApiType apiType) {
            var flow = Flow.builder()
                .selectors(List.of(HttpSelector.builder().path("/").pathOperator(Operator.STARTS_WITH).build()))
                .request(List.of(Step.builder().policy("policy").configuration("configuration").build()))
                .build();

            var flows = service.validateAndSanitizeHttpV4(apiType, List.of(flow));

            assertThat(flows).hasSize(1).containsExactly(flow);
        }

        @ParameterizedTest
        @EnumSource(value = ApiType.class, names = { "PROXY", "LLM_PROXY", "A2A_PROXY" })
        public void should_throw_exception_with_invalid_selector_for_http_based_proxy_api(ApiType apiType) {
            var flow = Flow.builder().name("bad_flow").selectors(List.of(new ChannelSelector())).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(apiType, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains selectors that couldn't apply to " + apiType.getLabel() + " API")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("invalidSelectors", "channel"));
        }

        @Test
        public void should_throw_exception_with_duplicated_selectors() {
            var flow = Flow.builder().name("bad_flow").selectors(List.of(new HttpSelector(), new HttpSelector())).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains duplicated selectors type")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("duplicatedSelectors", "http"));
        }

        @Test
        public void should_throw_exception_with_incorrect_policy_configuration() {
            when(policyValidationDomainService.validateAndSanitizeConfiguration(eq("my-policy"), eq("incorrect-configuration"))).thenThrow(
                InvalidDataException.class
            );

            var flow = Flow.builder()
                .name("bad_flow")
                .request(List.of(Step.builder().policy("my-policy").configuration("incorrect-configuration").build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable).isInstanceOf(InvalidDataException.class);
        }

        @Test
        public void should_throw_exception_with_invalid_selector_for_proxy_api() {
            var flow = Flow.builder().name("bad_flow").selectors(List.of(new ChannelSelector())).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains selectors that couldn't apply to proxy API")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("invalidSelectors", "channel"));
        }

        @Test
        public void should_throw_exception_with_invalid_selector_for_message_api() {
            var flow = Flow.builder().name("bad_flow").selectors(List.of(new HttpSelector())).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.MESSAGE, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains selectors that couldn't apply to message API")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("invalidSelectors", "http"));
        }

        @Test
        public void should_throw_exception_with_invalid_selector_for_mcp_api() {
            var flow = Flow.builder().name("bad_flow").selectors(List.of(new HttpSelector(), new ChannelSelector())).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.MCP_PROXY, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains selectors that couldn't apply to mcp-proxy API")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("invalidSelectors", "channel,http"));
        }

        @Test
        public void should_throw_exception_with_invalid_entrypoints() {
            var flow = Flow.builder()
                .name("bad_flow")
                .selectors(List.of(ChannelSelector.builder().entrypoints(Set.of(SSE_CONNECTOR_ID, "unknown", "unknown2")).build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeHttpV4(ApiType.MESSAGE, List.of(flow)));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [bad_flow] contains channel selector with invalid entrypoints")
                .extracting(th -> ((InvalidFlowException) th).getParameters())
                .asInstanceOf(InstanceOfAssertFactories.map(String.class, String.class))
                .contains(entry("flowName", "bad_flow"), entry("invalidEntrypoints", "unknown2,unknown"));
        }

        @Test
        void should_not_throw_on_valid_openapi_with_same_hierarchy_different_param_names() {
            // Simulate flows for the OpenAPI spec in the problem statement
            Flow flow1 = new Flow();
            flow1.setEnabled(true);
            HttpSelector selector1 = new HttpSelector();
            selector1.setPath("/factFiles/:activityId");
            flow1.setSelectors(List.of(selector1));

            Flow flow2 = new Flow();
            flow2.setEnabled(true);
            HttpSelector selector2 = new HttpSelector();
            selector2.setPath("/factFiles/:activityId/:id");
            flow2.setSelectors(List.of(selector2));

            Flow flow3 = new Flow();
            flow3.setEnabled(true);
            HttpSelector selector3 = new HttpSelector();
            selector3.setPath("/facts/:locationNodeId/:timeNodeId/:versionNodeId");
            flow3.setSelectors(List.of(selector3));

            Flow flow4 = new Flow();
            flow4.setEnabled(true);
            HttpSelector selector4 = new HttpSelector();
            selector4.setPath("/facts/:locationNodeId/:timeNodeId/:versionNodeId/:id");
            flow4.setSelectors(List.of(selector4));

            // Add all flows to a stream
            Stream<Flow> flows = Stream.of(flow1, flow2, flow3, flow4);

            // Should not throw
            assertThatNoException().isThrownBy(() -> service.validatePathParameters(ApiType.PROXY, flows, Stream.empty()));
        }

        @Test
        void should_not_throw_on_different_segment_counts() {
            Flow flow1 = new Flow();
            flow1.setEnabled(true);
            HttpSelector selector1 = new HttpSelector();
            selector1.setPath("/products/:productId/items/:itemId");
            flow1.setSelectors(List.of(selector1));

            Flow flow2 = new Flow();
            flow2.setEnabled(true);
            HttpSelector selector2 = new HttpSelector();
            selector2.setPath("/:productId");
            flow2.setSelectors(List.of(selector2));

            assertThatNoException().isThrownBy(() ->
                service.validatePathParameters(ApiType.PROXY, Stream.of(flow1, flow2), Stream.empty())
            );
        }

        @Test
        void should_not_throw_on_static_vs_param_segment() {
            Flow flow1 = new Flow();
            flow1.setEnabled(true);
            HttpSelector selector1 = new HttpSelector();
            selector1.setPath("/products/:productId/items/:itemId");
            flow1.setSelectors(List.of(selector1));

            Flow flow2 = new Flow();
            flow2.setEnabled(true);
            HttpSelector selector2 = new HttpSelector();
            selector2.setPath("/products/:productId/items/static");
            flow2.setSelectors(List.of(selector2));

            assertThatNoException().isThrownBy(() ->
                service.validatePathParameters(ApiType.PROXY, Stream.of(flow1, flow2), Stream.empty())
            );
        }

        @Test
        void should_throw_on_same_structure_all_params() {
            Flow flow1 = new Flow();
            flow1.setEnabled(true);
            HttpSelector selector1 = new HttpSelector();
            selector1.setPath("/products/:productId/items/:itemId");
            flow1.setSelectors(List.of(selector1));

            Flow flow2 = new Flow();
            flow2.setEnabled(true);
            HttpSelector selector2 = new HttpSelector();
            selector2.setPath("/products/:id/items/:itemId");
            flow2.setSelectors(List.of(selector2));

            assertThatThrownBy(() -> service.validatePathParameters(ApiType.PROXY, Stream.of(flow1, flow2), Stream.empty())).isInstanceOf(
                ValidationDomainException.class
            );
        }

        @Test
        void should_not_throw_on_duplicate_paths() {
            Flow flow1 = new Flow();
            flow1.setEnabled(true);
            HttpSelector selector1 = new HttpSelector();
            selector1.setPath("/products/:productId/items/:itemId");
            flow1.setSelectors(List.of(selector1));

            Flow flow2 = new Flow();
            flow2.setEnabled(true);
            HttpSelector selector2 = new HttpSelector();
            selector2.setPath("/products/:productId/items/:itemId");
            flow2.setSelectors(List.of(selector2));

            assertThatNoException().isThrownBy(() ->
                service.validatePathParameters(ApiType.PROXY, Stream.of(flow1, flow2), Stream.empty())
            );
        }
    }

    @Nested
    class ValidateAndSanitizeNativeV4 {

        private static final NativeApi KAFKA_API = ApiFixtures.aNativeApi().getApiDefinitionNativeV4();
        private static final NativeApi MQTT_API = ApiFixtures.aNativeMqttApi().getApiDefinitionNativeV4();

        private static Step step(String policy) {
            return Step.builder().policy(policy).configuration("{}").build();
        }

        @ParameterizedTest
        @EnumSource(NativeFlowLevel.class)
        void should_refuse_authenticated_connect_steps_on_a_kafka_api(NativeFlowLevel level) {
            var flow = NativeFlow.builder().name("kafka").authenticatedConnect(List.of(step("mqtt-acl"))).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, level));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [kafka] has authenticatedConnect steps, a phase not available on Kafka APIs");
        }

        @Test
        void should_refuse_entrypoint_connect_steps_on_a_plan_of_an_mqtt_api() {
            var flow = NativeFlow.builder().name("plan").entrypointConnect(List.of(step("ip-filtering"))).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.PLAN));

            assertThat(throwable)
                .isInstanceOf(InvalidFlowException.class)
                .hasMessage("The flow [plan] has entrypointConnect steps, a phase not available on the plans of MQTT APIs");
        }

        @Test
        void should_accept_both_connect_phases_on_the_flow_of_an_mqtt_api() {
            var flow = NativeFlow.builder()
                .entrypointConnect(List.of(step("ip-filtering")))
                .authenticatedConnect(List.of(step("mqtt-acl")))
                .build();

            var result = service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.API);

            assertThat(result).containsExactly(flow);
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("ip-filtering"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.ENTRYPOINT_CONNECT
            );
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("mqtt-acl"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.AUTHENTICATED_CONNECT
            );
        }

        @Test
        void should_check_each_phase_of_an_mqtt_flow_against_its_own_policy_phase() {
            var flow = NativeFlow.builder()
                .entrypointConnect(List.of(step("p-entrypoint-connect")))
                .authenticatedConnect(List.of(step("p-authenticated-connect")))
                .interact(List.of(step("p-interact")))
                .publish(List.of(step("p-publish")))
                .subscribe(List.of(step("p-subscribe")))
                .build();

            service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.API);

            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("p-entrypoint-connect"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.ENTRYPOINT_CONNECT
            );
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("p-authenticated-connect"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.AUTHENTICATED_CONNECT
            );
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("p-interact"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.INTERACT
            );
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("p-publish"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.PUBLISH
            );
            verify(policyValidationDomainService).validatePoliciesFlowPhase(
                List.of("p-subscribe"),
                ApiProtocolType.NATIVE_MQTT,
                FlowPhase.SUBSCRIBE
            );
        }

        @Test
        void should_accept_authenticated_connect_steps_on_a_plan_of_an_mqtt_api() {
            var flow = NativeFlow.builder().authenticatedConnect(List.of(step("mqtt-acl"))).build();

            var result = service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.PLAN);

            assertThat(result).containsExactly(flow);
        }

        @Test
        void should_refuse_a_step_whose_policy_does_not_declare_its_phase_on_an_mqtt_api() {
            doThrow(new UnexpectedPoliciesException(List.of("Kafka ACL"), "NATIVE_MQTT", "PUBLISH"))
                .when(policyValidationDomainService)
                .validatePoliciesFlowPhase(List.of("kafka-acl"), ApiProtocolType.NATIVE_MQTT, FlowPhase.PUBLISH);
            var flow = NativeFlow.builder().publish(List.of(step("kafka-acl"))).build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.API));

            assertThat(throwable).isInstanceOf(UnexpectedPoliciesException.class);
        }

        @Test
        void should_not_check_the_policy_phases_on_a_kafka_api() {
            var flow = NativeFlow.builder().entrypointConnect(List.of(step("ip-filtering"))).publish(List.of(step("kafka-acl"))).build();

            service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, NativeFlowLevel.PLAN);

            verify(policyValidationDomainService, never()).validatePoliciesFlowPhase(
                anyList(),
                any(ApiProtocolType.class),
                any(FlowPhase.class)
            );
        }

        @Test
        void should_accept_empty_flows() {
            NativeFlow flow = new NativeFlow();

            var result = service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, NativeFlowLevel.API);

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_accept_flow_with_steps() {
            var flow = NativeFlow.builder()
                .interact(List.of(Step.builder().policy("policy").configuration("configuration").build()))
                .build();

            var result = service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, NativeFlowLevel.API);

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_accept_flow_with_entrypoint_connect_steps() {
            var flow = NativeFlow.builder()
                .entrypointConnect(
                    List.of(Step.builder().policy("ip-filtering").configuration("{\"blacklistIps\":[\"127.0.0.1\"]}").build())
                )
                .build();

            var result = service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, NativeFlowLevel.API);

            assertThat(result).hasSize(1).containsExactly(flow);
        }

        @Test
        public void should_throw_exception_with_incorrect_policy_configuration() {
            when(policyValidationDomainService.validateAndSanitizeConfiguration(eq("my-policy"), eq("incorrect-configuration"))).thenThrow(
                InvalidDataException.class
            );

            var flow = NativeFlow.builder()
                .name("bad_flow")
                .interact(List.of(Step.builder().policy("my-policy").configuration("incorrect-configuration").build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow), KAFKA_API, NativeFlowLevel.API));

            assertThat(throwable).isInstanceOf(InvalidDataException.class);
        }

        @Test
        public void should_throw_exception_with_incorrect_authenticated_connect_policy_configuration() {
            when(policyValidationDomainService.validateAndSanitizeConfiguration(eq("my-policy"), eq("incorrect-configuration"))).thenThrow(
                InvalidDataException.class
            );

            var flow = NativeFlow.builder()
                .name("bad_flow")
                .authenticatedConnect(List.of(Step.builder().policy("my-policy").configuration("incorrect-configuration").build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow), MQTT_API, NativeFlowLevel.API));

            assertThat(throwable).isInstanceOf(InvalidDataException.class);
        }

        @Test
        public void should_throw_exception_with_multiple_flows() {
            var flow = NativeFlow.builder()
                .interact(List.of(Step.builder().policy("policy").configuration("configuration").build()))
                .build();

            var throwable = catchThrowable(() -> service.validateAndSanitizeNativeV4(List.of(flow, flow), KAFKA_API, NativeFlowLevel.API));

            assertThat(throwable).isInstanceOf(NativeApiWithMultipleFlowsException.class);
        }
    }

    @Nested
    class ValidatePathParameters {

        @ParameterizedTest
        @MethodSource("provideParameters")
        void should_test_overlapping_cases(String apiName, Map<String, List<String>> expectedOverlaps) throws IOException {
            final Api api = readApi(apiName);
            var throwable = catchThrowable(() -> service.validatePathParameters(api.getType(), api.getFlows().stream(), getPlanFlows(api)));

            if (expectedOverlaps.isEmpty()) {
                assertThat(throwable).isNull();
            } else {
                assertThat(throwable)
                    .isInstanceOf(ValidationDomainException.class)
                    .hasMessage("Some path parameters are used at different position across different flows.")
                    .is(
                        new Condition<>(
                            error -> {
                                final ValidationDomainException pathParamException = (ValidationDomainException) error;
                                assertThat(pathParamException.getParameters()).containsOnlyKeys(expectedOverlaps.keySet());
                                expectedOverlaps.forEach((key, value) ->
                                    value.forEach(expectedPath ->
                                        assertThat(pathParamException.getParameters().get(key)).contains(expectedPath)
                                    )
                                );
                                return true;
                            },
                            ""
                        )
                    );
            }
        }

        public static Stream<Arguments> provideParameters() {
            return Stream.of(
                Arguments.of("api-proxy-no-overlap", Map.of()),
                Arguments.of("api-proxy-no-flows", Map.of()),
                Arguments.of("api-message-no-overlap", Map.of()),
                Arguments.of("api-message-no-flows", Map.of()),
                Arguments.of("api-mcp-proxy-no-flows", Map.of()),
                Arguments.of("api-llm-proxy-no-flows", Map.of()),
                Arguments.of("api-llm-proxy-with-flows", Map.of()),
                Arguments.of("api-a2a-proxy-no-flows", Map.of()),
                Arguments.of("api-a2a-proxy-with-flows", Map.of())
            );
        }

        private static Api readApi(String name) throws IOException {
            ObjectMapper mapper = new ObjectMapper();
            return mapper.readValue(
                FlowValidationDomainService.class.getClassLoader().getResourceAsStream("apis/v4/pathparams/" + name + ".json"),
                Api.class
            );
        }

        private static Stream<Flow> getPlanFlows(Api api) {
            return Objects.requireNonNull(api.getPlans())
                .stream()
                .flatMap(plan -> plan.getFlows() == null ? Stream.empty() : plan.getFlows().stream());
        }
    }

    @Nested
    class XmlValidationRegistryStructuralChecks {

        @Test
        void should_reject_registry_source_on_message_api() {
            var step = Step.builder()
                .policy("xml-validation")
                .configuration(
                    """
                    {"schemaSource":"registry","registryResource":"sr","groupId":"g","artifactId":"a","version":"1"}
                    """
                )
                .build();
            var flow = Flow.builder().name("msg-flow").request(List.of(step)).build();

            assertThatThrownBy(() -> service.validateAndSanitizeHttpV4(ApiType.MESSAGE, List.of(flow)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("only supported on HTTP proxy APIs");
        }

        @Test
        void should_reject_missing_coordinates_on_proxy_api() {
            var step = Step.builder()
                .policy("xml-validation")
                .configuration(
                    """
                    {"schemaSource":"registry","registryResource":"sr"}
                    """
                )
                .build();
            var flow = Flow.builder().name("proxy-flow").request(List.of(step)).build();

            assertThatThrownBy(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("requires registryResource, groupId, artifactId, and version");
        }

        @Test
        void should_reject_inline_and_registry_combined() {
            var step = Step.builder()
                .policy("xml-validation")
                .configuration(
                    """
                    {"schemaSource":"registry","registryResource":"sr","groupId":"g","artifactId":"a","version":"1","xsdSchema":"<xs:schema/>"}
                    """
                )
                .build();
            var flow = Flow.builder().name("proxy-flow").request(List.of(step)).build();

            assertThatThrownBy(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("cannot be combined with inline xsdSchema");
        }

        @Test
        void should_accept_valid_registry_config_on_proxy_api() {
            var step = Step.builder()
                .policy("xml-validation")
                .configuration(
                    """
                    {"schemaSource":"registry","registryResource":"sr","groupId":"g","artifactId":"a","version":"1"}
                    """
                )
                .build();
            var flow = Flow.builder().name("proxy-flow").request(List.of(step)).build();

            assertThatNoException().isThrownBy(() -> service.validateAndSanitizeHttpV4(ApiType.PROXY, List.of(flow)));
        }
    }
}
