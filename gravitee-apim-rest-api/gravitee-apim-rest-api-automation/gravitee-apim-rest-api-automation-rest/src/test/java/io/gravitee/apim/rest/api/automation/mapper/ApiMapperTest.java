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
package io.gravitee.apim.rest.api.automation.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.api.model.crd.ApiCRDStatus;
import io.gravitee.apim.rest.api.automation.model.ApiV4Spec;
import io.gravitee.apim.rest.api.automation.model.BaseSelector;
import io.gravitee.apim.rest.api.automation.model.FlowV4;
import io.gravitee.apim.rest.api.automation.model.Listener;
import io.gravitee.apim.rest.api.automation.model.ListenerType;
import io.gravitee.apim.rest.api.automation.model.McpSelector;
import io.gravitee.apim.rest.api.automation.model.MqttListener;
import io.gravitee.apim.rest.api.automation.model.NavigationPath;
import io.gravitee.apim.rest.api.automation.model.PlanV4;
import io.gravitee.apim.rest.api.automation.model.PortalVisibility;
import io.gravitee.apim.rest.api.automation.model.Selector;
import io.gravitee.rest.api.management.v2.rest.model.ApiCRDSpec;
import io.gravitee.rest.api.management.v2.rest.model.PlanCRD;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiMapperTest {

    @Test
    void should_map_automation_navigation_path_to_core_with_all_fields() {
        var automation = new NavigationPath().path("/reference").displayName("Reference").order(1).visibility(PortalVisibility.PRIVATE);

        var core = ApiMapper.INSTANCE.map(automation);

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(core.path()).isEqualTo("/reference");
            soft.assertThat(core.displayName()).isEqualTo("Reference");
            soft.assertThat(core.order()).isEqualTo(1);
            soft.assertThat(core.visibility()).isEqualTo(io.gravitee.apim.core.portal.model.PortalVisibility.PRIVATE);
        });
    }

    @Test
    void should_map_automation_navigation_path_to_core_with_nulls_when_fields_missing() {
        var automation = new NavigationPath().path("/guides");

        var core = ApiMapper.INSTANCE.map(automation);

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(core.path()).isEqualTo("/guides");
            soft.assertThat(core.displayName()).isNull();
            soft.assertThat(core.order()).isNull();
            soft.assertThat(core.visibility()).isNull();
        });
    }

    @Test
    void should_return_null_when_mapping_null_automation_navigation_path() {
        assertThat(ApiMapper.INSTANCE.map((NavigationPath) null)).isNull();
    }

    @Test
    void should_map_core_navigation_path_to_automation_with_all_fields() {
        var core = new io.gravitee.apim.core.portal.model.NavigationPath(
            "/reference",
            "Reference",
            1,
            io.gravitee.apim.core.portal.model.PortalVisibility.PUBLIC
        );

        var automation = ApiMapper.INSTANCE.mapNavigationPath(core);

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(automation.getPath()).isEqualTo("/reference");
            soft.assertThat(automation.getDisplayName()).isEqualTo("Reference");
            soft.assertThat(automation.getOrder()).isEqualTo(1);
            soft.assertThat(automation.getVisibility()).isEqualTo(PortalVisibility.PUBLIC);
        });
    }

    @Test
    void should_map_core_navigation_path_to_automation_leaving_absent_fields_null() {
        var core = new io.gravitee.apim.core.portal.model.NavigationPath("/guides", null, null);

        var automation = ApiMapper.INSTANCE.mapNavigationPath(core);

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(automation.getPath()).isEqualTo("/guides");
            soft.assertThat(automation.getDisplayName()).isNull();
            soft.assertThat(automation.getOrder()).isNull();
            soft.assertThat(automation.getVisibility()).isNull();
        });
    }

    @Test
    void should_return_null_when_mapping_null_core_navigation_path() {
        assertThat(ApiMapper.INSTANCE.mapNavigationPath(null)).isNull();
    }

    @Test
    void should_keep_mcp_selector_when_mapping_automation_flow_to_management_flow() {
        var mcpSelector = new McpSelector().methods(Set.of("tools/call"));
        mcpSelector.setType(BaseSelector.TypeEnum.MCP);
        var automation = new FlowV4().name("mcp-flow").selectors(List.of(new Selector(mcpSelector)));

        var management = ApiMapper.INSTANCE.map(automation);

        assertThat(management.getSelectors())
            .singleElement()
            .extracting(io.gravitee.rest.api.management.v2.rest.model.Selector::getActualInstance)
            .isInstanceOfSatisfying(io.gravitee.rest.api.management.v2.rest.model.McpSelector.class, selector -> {
                assertThat(selector.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.BaseSelector.TypeEnum.MCP);
                assertThat(selector.getMethods()).containsExactly("tools/call");
            });
    }

    @Test
    void should_keep_mcp_selector_when_mapping_management_flow_to_automation_flow() {
        var mcpSelector = new io.gravitee.rest.api.management.v2.rest.model.McpSelector().methods(Set.of("tools/call"));
        mcpSelector.setType(io.gravitee.rest.api.management.v2.rest.model.BaseSelector.TypeEnum.MCP);
        var management = new io.gravitee.rest.api.management.v2.rest.model.FlowV4()
            .name("mcp-flow")
            .selectors(List.of(new io.gravitee.rest.api.management.v2.rest.model.Selector(mcpSelector)));

        var automation = ApiMapper.INSTANCE.map(management);

        assertThat(automation.getSelectors())
            .singleElement()
            .extracting(Selector::getActualInstance)
            .isInstanceOfSatisfying(McpSelector.class, selector -> {
                assertThat(selector.getType()).isEqualTo(BaseSelector.TypeEnum.MCP);
                assertThat(selector.getMethods()).containsExactly("tools/call");
            });
    }

    @Test
    void should_keep_an_mqtt_listener_through_the_write_and_the_read_mappings() {
        var mqttListener = new MqttListener().host("sensors");
        mqttListener.setType(ListenerType.MQTT);
        mqttListener.setServers(List.of("server-1"));

        var written = ApiMapper.INSTANCE.mapApiV4SpecListeners(new ApiV4Spec().listeners(List.of(new Listener(mqttListener))));
        var read = ApiMapper.INSTANCE.mapApiCRDSpecListeners(ApiCRDSpec.builder().listeners(written).build());

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(written).hasSize(1);
            soft
                .assertThat(written.getFirst().getActualInstance())
                .isInstanceOf(io.gravitee.rest.api.management.v2.rest.model.MqttListener.class);
            soft.assertThat(written.getFirst().getMqttListener().getHost()).isEqualTo("sensors");
            soft.assertThat(read).hasSize(1);
            soft.assertThat(read.getFirst().getMqttListener().getHost()).isEqualTo("sensors");
            soft.assertThat(read.getFirst().getMqttListener().getType()).isEqualTo(ListenerType.MQTT);
            soft.assertThat(read.getFirst().getMqttListener().getServers()).containsExactly("server-1");
        });
    }

    @Test
    void should_set_each_plan_order_from_its_list_position_starting_at_1() {
        var spec = new ApiV4Spec().plans(List.of(new PlanV4().hrid("x").name("X"), new PlanV4().hrid("y").name("Y")));

        var plans = ApiMapper.INSTANCE.mapApiV4SpecPlans(spec);

        assertThat(plans).containsOnlyKeys("x", "y");
        assertThat(plans.values()).extracting(PlanCRD::getOrder).containsExactly(1, 2);
    }

    @Test
    void should_fill_missing_plan_id_from_status() {
        var spec = new ApiV4Spec().plans(List.of(new PlanV4().hrid("a").name("A"), new PlanV4().hrid("b").name("B")));
        var status = ApiCRDStatus.builder().plans(Map.of("a", "id-a", "b", "id-b")).build();

        var state = ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(spec, status);

        assertThat(state.getPlans()).extracting(PlanV4::getId).containsExactly("id-a", "id-b");
    }

    @Test
    void should_keep_plan_id_sent_in_spec() {
        var spec = new ApiV4Spec().plans(List.of(new PlanV4().hrid("a").name("A").id("sent-id")));
        var status = ApiCRDStatus.builder().plans(Map.of("a", "other-id")).build();

        var state = ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(spec, status);

        assertThat(state.getPlans()).extracting(PlanV4::getId).containsExactly("sent-id");
    }

    @Test
    void should_leave_plan_id_null_when_status_has_no_plans() {
        var spec = new ApiV4Spec().plans(List.of(new PlanV4().hrid("a").name("A")));
        var status = ApiCRDStatus.builder().build();

        var state = ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(spec, status);

        assertThat(state.getPlans()).extracting(PlanV4::getId).containsOnlyNulls();
    }
}
