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
package io.gravitee.apim.core.logs_engine.domain_service;

import io.gravitee.apim.core.logs_engine.model.HttpMethod;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import lombok.NoArgsConstructor;

@NoArgsConstructor
public final class FilterContext {

    private Set<String> apiIds;
    private Set<String> applicationIds;
    private Set<String> planIds;
    private Set<HttpMethod> methods;
    private Set<Integer> statuses;
    private Set<String> statusCodeGroups;
    private Integer statusFrom;
    private Integer statusTo;
    private Set<String> entrypointIds;
    private Set<String> mcpMethods;
    private Set<String> transactionIds;
    private Set<String> requestIds;
    private String uri;
    private Long responseTimeFrom;
    private Long responseTimeTo;
    private Set<String> errorKeys;
    private Set<String> nativeClientIds;
    private Set<String> nativeClientSoftwareNames;
    private Set<String> nativeClientSoftwareVersions;
    private Set<String> nativePrincipals;
    private Set<String> apiProductIds;
    private Set<String> tenants;
    private String bodyText;

    private <T> Set<T> limitBy(Set<T> current, Set<T> incoming) {
        if (incoming == null) {
            return current;
        }
        if (current == null) {
            return new HashSet<>(incoming);
        }
        current.retainAll(incoming);
        return current;
    }

    public void limitByApiIds(Set<String> apiIds) {
        this.apiIds = limitBy(this.apiIds, apiIds);
    }

    public void limitByApplicationIds(Set<String> applicationIds) {
        this.applicationIds = limitBy(this.applicationIds, applicationIds);
    }

    public void limitByPlanIds(Set<String> planIds) {
        this.planIds = limitBy(this.planIds, planIds);
    }

    public void limitByHttpMethods(Set<HttpMethod> methods) {
        this.methods = limitBy(this.methods, methods);
    }

    public void limitByHttpStatuses(Set<Integer> statuses) {
        this.statuses = limitBy(this.statuses, statuses);
    }

    public void limitByStatusCodeGroups(Set<String> statusCodeGroups) {
        this.statusCodeGroups = limitBy(this.statusCodeGroups, statusCodeGroups);
    }

    public void limitByStatusFrom(Integer statusFrom) {
        if (statusFrom == null) {
            return;
        }
        this.statusFrom = statusFrom;
    }

    public void limitByStatusTo(Integer statusTo) {
        if (statusTo == null) {
            return;
        }
        this.statusTo = statusTo;
    }

    public void limitByEntrypointIds(Set<String> entrypointIds) {
        this.entrypointIds = limitBy(this.entrypointIds, entrypointIds);
    }

    public void limitByMcpMethods(Set<String> mcpMethods) {
        this.mcpMethods = limitBy(this.mcpMethods, mcpMethods);
    }

    public void limitByTransactionIds(Set<String> transactionIds) {
        this.transactionIds = limitBy(this.transactionIds, transactionIds);
    }

    public void limitByRequestIds(Set<String> requestIds) {
        this.requestIds = limitBy(this.requestIds, requestIds);
    }

    public void limitByErrorKeys(Set<String> errorKeys) {
        this.errorKeys = limitBy(this.errorKeys, errorKeys);
    }

    public void limitByNativeClientIds(Set<String> nativeClientIds) {
        this.nativeClientIds = limitBy(this.nativeClientIds, nativeClientIds);
    }

    public void limitByNativeClientSoftwareNames(Set<String> nativeClientSoftwareNames) {
        this.nativeClientSoftwareNames = limitBy(this.nativeClientSoftwareNames, nativeClientSoftwareNames);
    }

    public void limitByNativeClientSoftwareVersions(Set<String> nativeClientSoftwareVersions) {
        this.nativeClientSoftwareVersions = limitBy(this.nativeClientSoftwareVersions, nativeClientSoftwareVersions);
    }

    public void limitByNativePrincipals(Set<String> nativePrincipals) {
        this.nativePrincipals = limitBy(this.nativePrincipals, nativePrincipals);
    }

    public void limitByApiProductIds(Set<String> apiProductIds) {
        this.apiProductIds = limitBy(this.apiProductIds, apiProductIds);
    }

    public void limitByTenants(Set<String> tenants) {
        this.tenants = limitBy(this.tenants, tenants);
    }

    public void limitByUri(String uri) {
        if (uri == null) {
            return;
        }
        this.uri = uri;
    }

    public void limitByBodyText(String bodyText) {
        if (bodyText == null) {
            return;
        }
        this.bodyText = bodyText;
    }

    public void limitByResponseTimeFrom(Long responseTimeFrom) {
        if (responseTimeFrom == null) {
            return;
        }
        this.responseTimeFrom = responseTimeFrom;
    }

    public void limitByResponseTimeTo(Long responseTimeTo) {
        if (responseTimeTo == null) {
            return;
        }
        this.responseTimeTo = responseTimeTo;
    }

    public Optional<Set<String>> apiIds() {
        return Optional.ofNullable(apiIds);
    }

    public Optional<Set<String>> applicationIds() {
        return Optional.ofNullable(applicationIds);
    }

    public Optional<Set<String>> planIds() {
        return Optional.ofNullable(planIds);
    }

    public Optional<Set<HttpMethod>> methods() {
        return Optional.ofNullable(methods);
    }

    public Optional<Set<Integer>> statuses() {
        return Optional.ofNullable(statuses);
    }

    public Optional<Set<String>> statusCodeGroups() {
        return Optional.ofNullable(statusCodeGroups);
    }

    public Optional<Integer> statusFrom() {
        return Optional.ofNullable(statusFrom);
    }

    public Optional<Integer> statusTo() {
        return Optional.ofNullable(statusTo);
    }

    public Optional<Set<String>> entrypointIds() {
        return Optional.ofNullable(entrypointIds);
    }

    public Optional<Set<String>> mcpMethods() {
        return Optional.ofNullable(mcpMethods);
    }

    public Optional<Set<String>> transactionIds() {
        return Optional.ofNullable(transactionIds);
    }

    public Optional<Set<String>> requestIds() {
        return Optional.ofNullable(requestIds);
    }

    public Optional<String> uri() {
        return Optional.ofNullable(uri);
    }

    public Optional<Long> responseTimeFrom() {
        return Optional.ofNullable(responseTimeFrom);
    }

    public Optional<Long> responseTimeTo() {
        return Optional.ofNullable(responseTimeTo);
    }

    public Optional<Set<String>> errorKeys() {
        return Optional.ofNullable(errorKeys);
    }

    public Optional<Set<String>> nativeClientIds() {
        return Optional.ofNullable(nativeClientIds);
    }

    public Optional<Set<String>> nativeClientSoftwareNames() {
        return Optional.ofNullable(nativeClientSoftwareNames);
    }

    public Optional<Set<String>> nativeClientSoftwareVersions() {
        return Optional.ofNullable(nativeClientSoftwareVersions);
    }

    public Optional<Set<String>> nativePrincipals() {
        return Optional.ofNullable(nativePrincipals);
    }

    public Optional<Set<String>> apiProductIds() {
        return Optional.ofNullable(apiProductIds);
    }

    public Optional<Set<String>> tenants() {
        return Optional.ofNullable(tenants);
    }

    public Optional<String> bodyText() {
        return Optional.ofNullable(bodyText);
    }
}
