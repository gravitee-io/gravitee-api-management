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

import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.ApiProductFlows;
import io.gravitee.apim.core.api_product.model.UpdateApiProduct;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.definition.model.v4.AbstractApi;
import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.guardrail.Guardrail;
import io.gravitee.definition.model.v4.plan.AbstractPlan;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.NewApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.plan.BasePlanEntity;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The places of a definition that hold text for people, which the gateway never evaluates, by the type of the object a
 * caller checks. A path is a JSON pointer whose list elements go by index: {@code *} stands for one list element and a
 * final {@code **} for everything below. A place is never matched through the keys of a map, and a place not listed
 * here is checked, so a field a model gains is checked until it is listed.
 */
final class DescriptivePaths {

    /** The step lists of {@code Flow} and {@code NativeFlow}. */
    static final List<String> STEP_LISTS = List.of("request", "response", "subscribe", "publish", "entrypointConnect", "interact");

    static final DescriptivePaths NONE = new DescriptivePaths(List.of());
    static final DescriptivePaths STEP = listed("/name", "/description");
    static final DescriptivePaths FLOW = listed("/name", "/tags/*").and(
        STEP_LISTS.stream()
            .map(list -> STEP.under("/" + list + "/*"))
            .toArray(DescriptivePaths[]::new)
    );
    private static final DescriptivePaths PLAN_DEFINITION = listed("/name", "/tags/*").and(FLOW.under("/flows/*"));
    static final DescriptivePaths PLAN = PLAN_DEFINITION.and(
        listed(
            "/description",
            "/characteristics/*",
            "/commentMessage",
            "/generalConditions",
            "/excludedGroups/*",
            "/planTags/*",
            "/crossId",
            "/hrid"
        ),
        PLAN_DEFINITION.under("/planDefinitionHttpV4"),
        PLAN_DEFINITION.under("/planDefinitionNativeV4"),
        PLAN_DEFINITION.under("/planDefinitionV4")
    );
    static final DescriptivePaths API = listed(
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
        // Not the names of endpoints or of their groups: gateways before the failover change evaluate an endpoint's name.
        "/resources/*/name"
    ).and(PLAN.under("/plans/*"), FLOW.under("/flows/*"));
    static final DescriptivePaths API_PRODUCT = listed(
        "/name",
        "/description",
        "/version",
        "/groups/*",
        "/tags/*",
        "/primaryOwner/**",
        "/resources/*/name"
    );
    static final DescriptivePaths API_PRODUCT_FLOWS = FLOW.under("/flows/*");
    static final DescriptivePaths GUARDRAIL = listed("/name", "/resources/*/name").and(STEP.under("/policies/*"));

    private static final Pattern LIST_INDEX = Pattern.compile("[0-9]+");

    private final List<String> paths;
    // Every node of a definition is matched, so a path is only compared with the patterns that can match its first segment.
    private final Map<String, List<String[]>> patternsByFirstSegment;
    private final List<String[]> patternsStartingWithAWildcard;

    private DescriptivePaths(List<String> paths) {
        this.paths = List.copyOf(paths);
        var patterns = this.paths.stream().map(DescriptivePaths::segments).toList();
        this.patternsByFirstSegment = patterns
            .stream()
            .filter(pattern -> pattern.length > 0 && !isWildcard(pattern[0]))
            .collect(Collectors.groupingBy(pattern -> pattern[0]));
        this.patternsStartingWithAWildcard = patterns
            .stream()
            .filter(pattern -> pattern.length == 0 || isWildcard(pattern[0]))
            .toList();
    }

    /** @param definition what a caller checks; a type not listed here, a raw map among them, has no descriptive place */
    static DescriptivePaths of(@Nullable Object definition) {
        return switch (definition) {
            case UpdateApiEntity ignored -> API;
            case ApiEntity ignored -> API;
            case NewApiEntity ignored -> API;
            case AbstractApi ignored -> API;
            case BasePlanEntity ignored -> PLAN;
            case Plan ignored -> PLAN;
            case AbstractPlan ignored -> PLAN;
            case AbstractFlow ignored -> FLOW;
            case Step ignored -> STEP;
            case ApiProduct ignored -> API_PRODUCT;
            case UpdateApiProduct ignored -> API_PRODUCT;
            case ApiProductFlows ignored -> API_PRODUCT_FLOWS;
            case Guardrail ignored -> GUARDRAIL;
            // Jackson writes a collection in the order it iterates it, so each element keeps its index.
            case Collection<?> elements -> {
                var paths = new ArrayList<String>();
                var index = 0;
                for (var element : elements) {
                    paths.addAll(of(element).under("/" + index++).paths);
                }
                yield new DescriptivePaths(paths);
            }
            case null, default -> NONE;
        };
    }

    List<String> paths() {
        return paths;
    }

    boolean matches(String path) {
        var segments = segments(path);
        var candidates = segments.length == 0 ? List.<String[]>of() : patternsByFirstSegment.getOrDefault(segments[0], List.of());
        return (
            candidates.stream().anyMatch(pattern -> matches(pattern, segments)) ||
            patternsStartingWithAWildcard.stream().anyMatch(pattern -> matches(pattern, segments))
        );
    }

    private static boolean isWildcard(String segment) {
        return segment.equals("*") || segment.equals("**");
    }

    private static DescriptivePaths listed(String... paths) {
        return new DescriptivePaths(List.of(paths));
    }

    private DescriptivePaths under(String prefix) {
        return new DescriptivePaths(
            paths
                .stream()
                .map(path -> prefix + path)
                .toList()
        );
    }

    private DescriptivePaths and(DescriptivePaths... others) {
        return new DescriptivePaths(Stream.concat(paths.stream(), Arrays.stream(others).flatMap(other -> other.paths.stream())).toList());
    }

    private static boolean matches(String[] pattern, String[] path) {
        for (var i = 0; i < pattern.length; i++) {
            if (pattern[i].equals("**")) {
                return true;
            }
            if (i >= path.length || !(pattern[i].equals("*") ? LIST_INDEX.matcher(path[i]).matches() : pattern[i].equals(path[i]))) {
                return false;
            }
        }
        return pattern.length == path.length;
    }

    private static String[] segments(String path) {
        return path.isEmpty() ? new String[0] : path.substring(1).split("/", -1);
    }
}
