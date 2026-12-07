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
package io.gravitee.apim.core.secret.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.PlanFixtures;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.ApiProductFlows;
import io.gravitee.apim.core.api_product.model.UpdateApiProduct;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.guardrail.Guardrail;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.nativeapi.NativePlan;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.NewApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class DescriptivePathsTest {

    // The whole allowlist, one kind of definition per row; nested kinds are listed once and composed below.
    @Test
    void should_list_the_places_each_kind_of_definition_keeps_for_people() {
        assertThat(DescriptivePaths.STEP.paths()).containsExactlyInAnyOrder("/name", "/description");
        assertThat(DescriptivePaths.FLOW.paths()).containsExactlyInAnyOrderElementsOf(
            concat(
                Stream.of("/name", "/tags/*"),
                DescriptivePaths.STEP_LISTS.stream().flatMap(list -> under("/" + list + "/*", DescriptivePaths.STEP))
            )
        );
        var planDefinition = concat(Stream.of("/name", "/tags/*"), under("/flows/*", DescriptivePaths.FLOW));
        assertThat(DescriptivePaths.PLAN.paths()).containsExactlyInAnyOrderElementsOf(
            concat(
                planDefinition.stream(),
                Stream.of(
                    "/description",
                    "/characteristics/*",
                    "/commentMessage",
                    "/generalConditions",
                    "/excludedGroups/*",
                    "/planTags/*",
                    "/crossId",
                    "/hrid"
                ),
                Stream.of("/planDefinitionHttpV4", "/planDefinitionNativeV4", "/planDefinitionV4").flatMap(definition ->
                    planDefinition.stream().map(path -> definition + path)
                )
            )
        );
        assertThat(DescriptivePaths.API.paths()).containsExactlyInAnyOrderElementsOf(
            concat(
                Stream.of(
                    "/name",
                    "/description",
                    "/apiVersion",
                    "/labels/*",
                    "/tags/*",
                    "/categories/*",
                    "/groups/*",
                    "/metadata/**",
                    "/primaryOwner/**",
                    "/picture",
                    "/pictureUrl",
                    "/background",
                    "/backgroundUrl",
                    "/crossId",
                    "/hrid",
                    "/resources/*/name"
                ),
                under("/plans/*", DescriptivePaths.PLAN),
                under("/flows/*", DescriptivePaths.FLOW)
            )
        );
        assertThat(DescriptivePaths.API_PRODUCT.paths()).containsExactlyInAnyOrder(
            "/name",
            "/description",
            "/version",
            "/groups/*",
            "/tags/*",
            "/primaryOwner/**",
            "/resources/*/name"
        );
        assertThat(DescriptivePaths.API_PRODUCT_FLOWS.paths()).containsExactlyInAnyOrderElementsOf(
            under("/flows/*", DescriptivePaths.FLOW).toList()
        );
        assertThat(DescriptivePaths.GUARDRAIL.paths()).containsExactlyInAnyOrderElementsOf(
            concat(Stream.of("/name", "/resources/*/name"), under("/policies/*", DescriptivePaths.STEP))
        );
        assertThat(DescriptivePaths.NONE.paths()).isEmpty();
    }

    static Stream<Arguments> kinds() {
        return Stream.of(
            Arguments.of(new UpdateApiEntity(), DescriptivePaths.API),
            Arguments.of(new ApiEntity(), DescriptivePaths.API),
            Arguments.of(new NewApiEntity(), DescriptivePaths.API),
            Arguments.of(new Api(), DescriptivePaths.API),
            Arguments.of(new NativeApi(), DescriptivePaths.API),
            Arguments.of(new PlanEntity(), DescriptivePaths.PLAN),
            Arguments.of(PlanFixtures.aPlanHttpV4(), DescriptivePaths.PLAN),
            Arguments.of(new Plan(), DescriptivePaths.PLAN),
            Arguments.of(new NativePlan(), DescriptivePaths.PLAN),
            Arguments.of(new Flow(), DescriptivePaths.FLOW),
            Arguments.of(new NativeFlow(), DescriptivePaths.FLOW),
            Arguments.of(new Step(), DescriptivePaths.STEP),
            Arguments.of(ApiProduct.builder().build(), DescriptivePaths.API_PRODUCT),
            Arguments.of(UpdateApiProduct.builder().build(), DescriptivePaths.API_PRODUCT),
            Arguments.of(new ApiProductFlows(null, List.of()), DescriptivePaths.API_PRODUCT_FLOWS),
            Arguments.of(Guardrail.builder().build(), DescriptivePaths.GUARDRAIL),
            Arguments.of(Map.of("name", "x"), DescriptivePaths.NONE),
            Arguments.of("text", DescriptivePaths.NONE)
        );
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void should_pick_the_places_of_the_kind_of_definition_checked(Object definition, DescriptivePaths expected) {
        assertThat(DescriptivePaths.of(definition)).isSameAs(expected);
    }

    @Test
    void should_place_each_element_of_a_list_by_its_index() {
        var paths = DescriptivePaths.of(Arrays.asList(new Plan(), List.of(new Flow()), Map.of("name", "x")));

        assertThat(paths.matches("/0/name")).isTrue();
        assertThat(paths.matches("/1/0/request/2/description")).isTrue();
        assertThat(paths.matches("/2/name")).isFalse();
        assertThat(paths.matches("/1/name")).isFalse();
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
            "/name|true",
            "/metadata|true",
            "/metadata/3/value|true",
            "/labels/0|true",
            "/plans/1/flows/0/response/2/name|true",
            "/flows/0/name|true",
            "/flows/0/request/0/condition|false",
            "/flows/0/request/0/configuration/name|false",
            "/labels/name|false",
            "/responseTemplates/name/*~1*/body|false",
            "/responseTemplates/DEFAULT/*~1*/headers/description|false",
            "/properties/0/value|false",
            "/version|false",
            "/endpointGroups/0/name|false",
            "/endpointGroups/0/endpoints/0/name|false",
            "/endpointGroups/0/sharedConfiguration|false",
            "/endpointGroups/0/endpoints/0/configuration|false",
            "/resources/0/configuration|false",
            "/analytics/logging/condition|false",
            "/name/x|false",
            "|false",
        }
    )
    void should_match_an_api_path_only_where_it_is_listed(String path, boolean descriptive) {
        assertThat(DescriptivePaths.API.matches(path == null ? "" : path)).isEqualTo(descriptive);
    }

    @Test
    void should_know_every_step_list_of_the_flow_models() {
        var stepLists = Stream.of(Flow.class, NativeFlow.class)
            .flatMap(flow -> Arrays.stream(flow.getDeclaredFields()))
            .filter(
                field ->
                    field.getGenericType() instanceof ParameterizedType list &&
                    list.getRawType() == List.class &&
                    list.getActualTypeArguments()[0] == Step.class
            )
            .map(field -> field.getName())
            .distinct()
            .toList();

        assertThat(DescriptivePaths.STEP_LISTS).containsExactlyInAnyOrderElementsOf(stepLists);
    }

    private static Stream<String> under(String prefix, DescriptivePaths paths) {
        return paths
            .paths()
            .stream()
            .map(path -> prefix + path);
    }

    @SafeVarargs
    private static List<String> concat(Stream<String>... parts) {
        return Arrays.stream(parts)
            .flatMap(part -> part)
            .toList();
    }
}
