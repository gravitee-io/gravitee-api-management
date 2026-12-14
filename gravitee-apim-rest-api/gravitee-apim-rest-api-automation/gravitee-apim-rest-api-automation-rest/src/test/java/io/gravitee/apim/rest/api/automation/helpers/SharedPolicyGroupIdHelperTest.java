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
package io.gravitee.apim.rest.api.automation.helpers;

import static io.gravitee.apim.rest.api.automation.helpers.SharedPolicyGroupIdHelper.SHARED_POLICY_GROUP_ID_FIELD;
import static io.gravitee.apim.rest.api.automation.resource.ApisResource.HRID_FIELD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroupPolicyPlugin;
import io.gravitee.apim.rest.api.automation.model.ApiV4Spec;
import io.gravitee.apim.rest.api.automation.model.FlowV4;
import io.gravitee.apim.rest.api.automation.model.PlanV4;
import io.gravitee.apim.rest.api.automation.model.StepV4;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SharedPolicyGroupIdHelperTest {

    static final String SPG_POLICY = SharedPolicyGroupPolicyPlugin.SHARED_POLICY_GROUP_POLICY_ID;

    private static StepV4 spgStep(String name) {
        return new StepV4().name(name).policy(SPG_POLICY).configuration(new HashMap<>(Map.of("sharedPolicyGroupId", "some-id")));
    }

    private static StepV4 spgStepWithExistingHrid(String name, String hrid) {
        return new StepV4()
            .name(name)
            .policy(SPG_POLICY)
            .configuration(new HashMap<>(Map.of("sharedPolicyGroupId", "some-id", HRID_FIELD, hrid)));
    }

    private static StepV4 nonSpgStep(String name) {
        return new StepV4().name(name).policy("rate-limit").configuration(new HashMap<>(Map.of("rate", "10")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> config(StepV4 step) {
        return (Map<String, Object>) step.getConfiguration();
    }

    @Nested
    class AddHRID {

        @Test
        void should_add_hrid_to_request_phase() {
            var step = spgStep("My SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "my-spg");
        }

        @Test
        void should_add_hrid_to_response_phase() {
            var step = spgStep("Response SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().response(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "response-spg");
        }

        @Test
        void should_add_hrid_to_subscribe_phase() {
            var step = spgStep("Subscribe SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().subscribe(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "subscribe-spg");
        }

        @Test
        void should_add_hrid_to_publish_phase() {
            var step = spgStep("Publish SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().publish(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "publish-spg");
        }

        @Test
        void should_add_hrid_to_interact_phase() {
            var step = spgStep("Interact SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().interact(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "interact-spg");
        }

        @Test
        void should_add_hrid_to_authenticated_connect_phase() {
            var step = spgStep("Authenticated SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().authenticatedConnect(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "authenticated-spg");
        }

        @Test
        void should_add_hrid_to_entrypoint_connect_phase() {
            var step = spgStep("Connect SPG");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().entrypointConnect(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "connect-spg");
        }

        @Test
        void should_not_overwrite_existing_hrid() {
            var step = spgStepWithExistingHrid("My SPG", "custom-hrid");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "custom-hrid");
        }

        @Test
        void should_ignore_non_spg_steps() {
            var step = nonSpgStep("Rate Limit");
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).doesNotContainKey(HRID_FIELD);
        }

        @Test
        void should_add_hrid_to_plan_flows() {
            var step = spgStep("Plan SPG");
            var plan = new PlanV4().flows(List.of(new FlowV4().request(List.of(step))));
            var spec = new ApiV4Spec().plans(List.of(plan));

            SharedPolicyGroupIdHelper.addHRID(spec);

            assertThat(config(step)).containsEntry(HRID_FIELD, "plan-spg");
        }

        @Test
        void should_handle_null_flows() {
            var spec = new ApiV4Spec().flows(null).plans(null);

            assertThatCode(() -> SharedPolicyGroupIdHelper.addHRID(spec)).doesNotThrowAnyException();
        }
    }

    @Nested
    class AddSharedPolicyGroupIdFromHrid {

        static final AuditInfo AUDIT = AuditInfo.builder().organizationId("organization-id").environmentId("environment-id").build();

        private static StepV4 spgStepWithHrid(String hrid) {
            return new StepV4().name("SPG").policy(SPG_POLICY).configuration(new HashMap<>(Map.of(HRID_FIELD, hrid)));
        }

        @Test
        void should_add_the_shared_policy_group_id_to_every_phase() {
            var request = spgStepWithHrid("my-spg");
            var response = spgStepWithHrid("my-spg");
            var subscribe = spgStepWithHrid("my-spg");
            var publish = spgStepWithHrid("my-spg");
            var interact = spgStepWithHrid("my-spg");
            var entrypointConnect = spgStepWithHrid("my-spg");
            var authenticatedConnect = spgStepWithHrid("my-spg");
            var flow = new FlowV4()
                .request(List.of(request))
                .response(List.of(response))
                .subscribe(List.of(subscribe))
                .publish(List.of(publish))
                .interact(List.of(interact))
                .entrypointConnect(List.of(entrypointConnect))
                .authenticatedConnect(List.of(authenticatedConnect));
            var spec = new ApiV4Spec().flows(List.of(flow));
            var expectedId = HRIDToUUID.sharedPolicyGroup().context(AUDIT).hrid("my-spg").crossId();

            SharedPolicyGroupIdHelper.addSharedPolicyGroupIdFromHrid(spec, AUDIT);

            for (var step : List.of(request, response, subscribe, publish, interact, entrypointConnect, authenticatedConnect)) {
                assertThat(config(step)).containsEntry(SHARED_POLICY_GROUP_ID_FIELD, expectedId);
            }
        }
    }

    @Nested
    class ReplaceSharedPolicyGroupIdWithHrid {

        static final String CROSS_ID = "spg-cross-id";
        static final Function<String, Optional<String>> HRID_OF_CROSS_ID = crossId ->
            CROSS_ID.equals(crossId) ? Optional.of("ns-spg") : Optional.empty();

        private static StepV4 spgStep(Map<String, Object> configuration) {
            return new StepV4().name("SPG").policy(SPG_POLICY).configuration(new HashMap<>(configuration));
        }

        @Test
        void should_resolve_a_blank_hrid() {
            var step = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, "ns-spg"));
        }

        @Test
        void should_resolve_an_absent_hrid() {
            var step = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID));
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().response(List.of(step))));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, "ns-spg"));
        }

        @Test
        void should_keep_a_set_hrid() {
            var step = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, "other-spg"));
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, "other-spg"));
        }

        @Test
        void should_keep_the_blank_hrid_when_the_cross_id_is_unknown() {
            var step = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, "unknown-cross-id", HRID_FIELD, ""));
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, ""));
        }

        @Test
        void should_ignore_non_spg_steps() {
            var step = new StepV4()
                .name("Rate Limit")
                .policy("rate-limit")
                .configuration(new HashMap<>(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, "rate", "10")));
            var spec = new ApiV4Spec().flows(List.of(new FlowV4().request(List.of(step))));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsOnly(Map.entry(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID), Map.entry("rate", "10"));
        }

        @Test
        void should_resolve_every_phase() {
            var request = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var response = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var subscribe = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var publish = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var interact = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var connect = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var authenticatedConnect = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var flow = new FlowV4()
                .request(List.of(request))
                .response(List.of(response))
                .subscribe(List.of(subscribe))
                .publish(List.of(publish))
                .interact(List.of(interact))
                .entrypointConnect(List.of(connect))
                .authenticatedConnect(List.of(authenticatedConnect));
            var spec = new ApiV4Spec().flows(List.of(flow));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            for (var step : List.of(request, response, subscribe, publish, interact, connect, authenticatedConnect)) {
                assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, "ns-spg"));
            }
        }

        @Test
        void should_resolve_plan_flows() {
            var step = spgStep(Map.of(SHARED_POLICY_GROUP_ID_FIELD, CROSS_ID, HRID_FIELD, ""));
            var plan = new PlanV4().flows(List.of(new FlowV4().request(List.of(step))));
            var spec = new ApiV4Spec().plans(List.of(plan));

            SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID);

            assertThat(config(step)).containsExactly(Map.entry(HRID_FIELD, "ns-spg"));
        }

        @Test
        void should_handle_null_flows() {
            var spec = new ApiV4Spec().flows(null).plans(null);

            assertThatCode(() ->
                SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, HRID_OF_CROSS_ID)
            ).doesNotThrowAnyException();
        }
    }
}
