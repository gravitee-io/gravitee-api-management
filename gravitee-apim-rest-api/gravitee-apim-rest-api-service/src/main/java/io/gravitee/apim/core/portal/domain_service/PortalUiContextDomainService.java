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
package io.gravitee.apim.core.portal.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.apim.core.environment.crud_service.EnvironmentCrudService;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.apim.core.installation.model.InstallationType;
import io.gravitee.apim.core.portal.crud_service.PortalCrudService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
public class PortalUiContextDomainService {

    private final AccessPointQueryService accessPoints;
    private final EnvironmentCrudService environments;
    private final InstallationTypeDomainService installation;
    private final PortalCrudService portals;
    private final PortalUrlDomainService urls;

    public record UiContext(ExecutionContext context, Optional<Portal> portal) {
        public boolean nextOnly() {
            return portal.isPresent() && !portal.get().isDefault();
        }
    }

    // A separate Portal API host is legitimate for bootstrap. A conflicting UI binding is not.
    public record Address(boolean registered, Optional<UiContext> binding) {
        private static final Address UNREGISTERED = new Address(false, Optional.empty());
        private static final Address CONFLICT = new Address(true, Optional.empty());
    }

    public Address lookup(PortalHost host, ExecutionContext request, String configuredEnvironment) {
        var points = accessPoints.findPortalUiByHost(host.value());
        if (points.isEmpty()) {
            return standaloneAddress(host, configuredEnvironment);
        }
        if (
            configuredEnvironment != null &&
            points.size() > 1 &&
            installation.get() == InstallationType.STANDALONE &&
            points.stream().anyMatch(point -> !configuredEnvironment.equals(point.getReferenceId()))
        ) {
            return sharedStandaloneAddress(host, points, request, configuredEnvironment);
        }
        return new Address(
            true,
            fromAccessPoints(points, request, false).filter(
                ui -> configuredEnvironment == null || configuredEnvironment.equals(ui.context().getEnvironmentId())
            )
        );
    }

    public boolean conflictsWithPortalApi(PortalHost host, String environmentId) {
        // GraviteeContextFilter also looks up the server name without its port. Keep bracketed IPv6 addresses intact.
        var authority = host.value();
        var serverName = authority.replaceFirst(":\\d+$", "");
        return (
            conflictsWithPortalApi(serverName, environmentId) ||
            (!serverName.equals(authority) && conflictsWithPortalApi(authority, environmentId))
        );
    }

    private boolean conflictsWithPortalApi(String host, String environmentId) {
        return accessPoints
            .findByHost(host)
            .stream()
            .anyMatch(
                point ->
                    point.getTarget() == AccessPoint.Target.PORTAL_API &&
                    point.getReferenceType() == AccessPoint.ReferenceType.ENVIRONMENT &&
                    !environmentId.equals(point.getReferenceId())
            );
    }

    // An explicit environment can only narrow existing default portal bindings on this host.
    private Address sharedStandaloneAddress(PortalHost host, List<AccessPoint> points, ExecutionContext request, String environmentId) {
        var bindings = new HashMap<String, UiContext>();
        for (var point : points) {
            if (point.getTarget() != AccessPoint.Target.PORTAL_INSTANCE || bindings.containsKey(point.getReferenceId())) {
                return Address.CONFLICT;
            }
            var binding = fromAccessPoints(List.of(point), request, true);
            if (binding.isEmpty()) {
                return Address.CONFLICT;
            }
            bindings.put(point.getReferenceId(), binding.get());
        }

        var selected = bindings.get(environmentId);
        if (selected == null) {
            return Address.CONFLICT;
        }
        var organizationId = selected.context().getOrganizationId();
        if (
            bindings
                .values()
                .stream()
                .anyMatch(ui -> !organizationId.equals(ui.context().getOrganizationId())) ||
            urls.resolveDefaultPortalUrlOfAnyEnvironment(environmentId).map(PortalHost::of).filter(host::equals).isEmpty()
        ) {
            return Address.CONFLICT;
        }
        return new Address(true, Optional.of(selected));
    }

    private Optional<UiContext> fromAccessPoints(List<AccessPoint> points, ExecutionContext request, boolean requireDefault) {
        var environmentId = points.getFirst().getReferenceId();
        if (
            environmentId == null ||
            environmentId.isBlank() ||
            points
                .stream()
                .anyMatch(
                    point ->
                        point.getReferenceType() != AccessPoint.ReferenceType.ENVIRONMENT || !environmentId.equals(point.getReferenceId())
                )
        ) {
            return Optional.empty();
        }
        var environment = environments.get(environmentId);
        var context = new ExecutionContext(environment.getOrganizationId(), environmentId);
        if (!context.hasOrganizationId() || (installation.isMultiTenant() && !context.equals(request))) {
            return Optional.empty();
        }

        var instances = points
            .stream()
            .filter(point -> point.getTarget() == AccessPoint.Target.PORTAL_INSTANCE)
            .toList();
        if (instances.isEmpty()) {
            return Optional.of(new UiContext(context, Optional.empty()));
        }
        if (instances.size() != 1 || instances.getFirst().getId() == null) {
            return Optional.empty();
        }
        var addressed = portals.findByAccessPointId(instances.getFirst().getId());
        if (
            addressed
                .stream()
                .anyMatch(
                    portal ->
                        !environmentId.equals(portal.getEnvironmentId()) || !context.getOrganizationId().equals(portal.getOrganizationId())
                )
        ) {
            return Optional.empty();
        }
        if (requireDefault && addressed.stream().filter(Portal::isDefault).count() != 1) {
            return Optional.empty();
        }
        // Several existing portals can share the environment's address. A dedicated additional portal is Next-only.
        return Portal.defaultOrOnly(addressed).map(portal -> new UiContext(context, Optional.of(portal)));
    }

    public Address standaloneAddress(PortalHost host, String configuredEnvironment) {
        if (installation.isMultiTenant()) {
            return Address.UNREGISTERED;
        }
        var matches = environments
            .findAll()
            .stream()
            .filter(environment ->
                urls.resolveDefaultPortalUrlOfAnyEnvironment(environment.getId()).map(PortalHost::of).filter(host::equals).isPresent()
            )
            .toList();
        if (matches.isEmpty()) {
            return Address.UNREGISTERED;
        }
        var selected = matches
            .stream()
            .filter(env -> configuredEnvironment == null || configuredEnvironment.equals(env.getId()))
            .toList();
        if (selected.size() != 1 || selected.getFirst().getOrganizationId() == null) {
            return Address.CONFLICT;
        }
        Environment environment = selected.getFirst();
        var context = new ExecutionContext(environment.getOrganizationId(), environment.getId());
        return new Address(true, Optional.of(new UiContext(context, Optional.empty())));
    }
}
