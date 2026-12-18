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
package io.gravitee.rest.api.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.alert.api.trigger.command.ResolvePropertyCommand;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AlertService_ResolvePropertiesTest extends AlertServiceTest {

    @BeforeEach
    void setUpAlertService() throws Exception {
        setup();
    }

    @Test
    void should_resolve_only_documented_api_properties() throws Exception {
        Map<String, Object> documented = Map.of(
            "id",
            "api-id",
            "name",
            "My API",
            "version",
            "1.0",
            "apiVersion",
            "1.0",
            "description",
            "A description",
            "primaryOwner",
            Map.of("email", "owner@example.com", "displayName", "Owner"),
            "tags",
            List.of("internal"),
            "labels",
            List.of("label"),
            "metadata",
            Map.of("team", "core")
        );
        Map<String, Object> api = new HashMap<>(documented);
        api.put("listeners", List.of(Map.of("type", "http")));
        api.put("endpointGroups", List.of(Map.of("name", "default")));
        api.put("flows", List.of(Map.of("name", "flow")));
        api.put("plans", List.of(Map.of("id", "plan-id")));
        api.put("groups", List.of("group-id"));
        api.put("anyFutureField", "value");
        when(apiService.findByIdAsMap("api-id")).thenReturn(api);

        assertThat(resolve(Map.of("api", "api-id"))).isEqualTo(Map.of("api", documented));
    }

    @Test
    void should_resolve_only_documented_plan_properties() throws Exception {
        Map<String, Object> documented = Map.of("id", "plan-id", "name", "My plan", "description", "A description");
        Map<String, Object> plan = new HashMap<>(documented);
        plan.put("securityDefinition", "{}");
        plan.put("selectionRule", "#context");
        plan.put("definition", "{}");
        when(planService.findByIdAsMap("plan-id")).thenReturn(plan);

        assertThat(resolve(Map.of("plan", "plan-id"))).isEqualTo(Map.of("plan", documented));
    }

    @Test
    void should_keep_null_values_of_documented_properties() throws Exception {
        Map<String, Object> api = new HashMap<>();
        api.put("id", "api-id");
        api.put("description", null);
        when(apiService.findByIdAsMap("api-id")).thenReturn(api);

        assertThat(resolve(Map.of("api", "api-id")).get("api")).isEqualTo(api);
    }

    @Test
    void should_resolve_the_whole_application() throws Exception {
        Map<String, Object> application = Map.of("id", "app-id", "name", "My app", "status", "ACTIVE");
        when(applicationService.findByIdAsMap("app-id")).thenReturn(application);

        assertThat(resolve(Map.of("application", "app-id"))).isEqualTo(Map.of("application", application));
    }

    @Test
    void should_flag_deleted_api_and_plan() throws Exception {
        when(apiService.findByIdAsMap("api-id")).thenThrow(new ApiNotFoundException("api-id"));
        when(planService.findByIdAsMap("plan-id")).thenThrow(new PlanNotFoundException("plan-id"));

        assertThat(resolve(Map.of("api", "api-id", "plan", "plan-id"))).isEqualTo(
            Map.of("api", Map.of("deleted", "true", "name", "Deleted API"), "plan", Map.of("deleted", "true", "name", "Deleted plan"))
        );
    }

    private Map<String, Map<String, Object>> resolve(Map<String, String> properties) {
        ArgumentCaptor<TriggerProvider.Listener> listeners = ArgumentCaptor.forClass(TriggerProvider.Listener.class);
        verify(triggerProvider, atLeastOnce()).addListener(listeners.capture());
        var listener = listeners
            .getAllValues()
            .stream()
            .filter(TriggerProvider.OnCommandResultListener.class::isInstance)
            .map(TriggerProvider.OnCommandResultListener.class::cast)
            .findFirst()
            .orElseThrow();

        Map<String, Map<String, Object>> resolved = new HashMap<>();
        listener.<Map<String, Map<String, Object>>>doOnCommand(new ResolvePropertyCommand(properties), resolved::putAll);
        return resolved;
    }
}
