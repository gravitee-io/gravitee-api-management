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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import inmemory.AccessPointQueryServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.InstallationTypeDomainServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.installation.model.InstallationType;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PortalUiContextDomainServiceTest {

    private final AccessPointQueryServiceInMemory points = new AccessPointQueryServiceInMemory();
    private final EnvironmentCrudServiceInMemory environments = new EnvironmentCrudServiceInMemory();
    private final InstallationTypeDomainServiceInMemory installation = new InstallationTypeDomainServiceInMemory();
    private final PortalCrudServiceInMemory portals = new PortalCrudServiceInMemory();
    private final InstallationAccessQueryService urls = mock(InstallationAccessQueryService.class);
    private final PortalUiContextDomainService service = new PortalUiContextDomainService(
        points,
        environments,
        installation,
        portals,
        new PortalUrlDomainService(urls)
    );
    private final PortalHost host = new PortalHost("a.example.org");
    private final ExecutionContext context = new ExecutionContext("org", "a");

    @BeforeEach
    void init() {
        environments.initWith(
            List.of(
                Environment.builder().id("a").organizationId("org").build(),
                Environment.builder().id("b").organizationId("org").build()
            )
        );
        installation.set(InstallationType.MULTI_TENANT);
    }

    @Test
    void should_require_an_exact_portal_access_point_and_matching_tenant() {
        points.initWith(List.of(shared("a"), shared("b").toBuilder().host("b.example.org").build()));
        assertThat(service.lookup(host, context, null).binding().orElseThrow().context()).isEqualTo(context);
        assertThat(service.lookup(host, new ExecutionContext("org", "b"), null).binding()).isEmpty();
        assertThat(service.lookup(host, new ExecutionContext(), null).binding()).isEmpty();
        assertThat(
            service
                .lookup(new PortalHost("b.example.org"), new ExecutionContext("org", "b"), null)
                .binding()
                .orElseThrow()
                .context()
                .getEnvironmentId()
        ).isEqualTo("b");
        assertThat(service.lookup(new PortalHost("a.example.org:8443"), context, null).binding()).isEmpty();
        points.initWith(List.of(shared("a").toBuilder().referenceType(AccessPoint.ReferenceType.ORGANIZATION).build()));
        assertThat(service.lookup(host, context, null).binding()).isEmpty();
    }

    @Test
    void should_check_the_server_name_without_conflating_distinct_port_bindings() {
        var api = shared("a").toBuilder().target(AccessPoint.Target.PORTAL_API).build();
        points.initWith(List.of(api));
        assertThat(service.conflictsWithPortalApi(new PortalHost("a.example.org:443"), "b")).isTrue();
        assertThat(service.conflictsWithPortalApi(new PortalHost("a.example.org:443"), "a")).isFalse();

        points.initWith(List.of(api.toBuilder().host("localhost:4101").build()));
        assertThat(service.conflictsWithPortalApi(new PortalHost("localhost:4101"), "b")).isTrue();
        assertThat(service.conflictsWithPortalApi(new PortalHost("localhost:4161"), "b")).isFalse();

        points.initWith(List.of(api.toBuilder().host("[::1]").build()));
        assertThat(service.conflictsWithPortalApi(new PortalHost("[::1]:80"), "b")).isTrue();
        assertThat(service.conflictsWithPortalApi(new PortalHost("[::2]:80"), "b")).isFalse();
    }

    @Test
    void should_accept_only_one_matching_configured_standalone_address() {
        installation.reset();
        when(urls.getPortalUrlOfAnyEnvironment("a")).thenReturn("https://a.example.org/apim-portal");
        when(urls.getPortalUrlOfAnyEnvironment("b")).thenReturn("https://b.example.org");
        assertThat(service.lookup(host, new ExecutionContext(), null).binding().orElseThrow().context()).isEqualTo(context);
        assertThat(service.lookup(new PortalHost("unknown.example.org"), new ExecutionContext(), null).binding()).isEmpty();
        when(urls.getPortalUrlOfAnyEnvironment("b")).thenReturn("https://a.example.org");
        assertThat(service.lookup(host, new ExecutionContext(), null).binding()).isEmpty();
    }

    @Test
    void should_reject_orphaned_and_cross_organization_instances_and_allow_shared_defaults() {
        points.initWith(List.of(shared("a").toBuilder().target(AccessPoint.Target.PORTAL_INSTANCE).id("instance").build()));
        assertThat(service.lookup(host, context, null).binding()).isEmpty();
        portals.initWith(List.of(Portal.create("a", "other", "Partners", "instance")));
        assertThat(service.lookup(host, context, null).binding()).isEmpty();
        portals.initWith(List.of(Portal.createDefault("a", "org", "Main", "instance"), Portal.create("a", "org", "Partners", "instance")));
        assertThat(service.lookup(host, context, null).binding().orElseThrow().nextOnly()).isFalse();
    }

    @Test
    void should_only_narrow_shared_standalone_defaults_to_an_explicit_matching_address() {
        var first = Portal.createDefault("a", "org", "First", "ap-a");
        var second = Portal.createDefault("b", "org", "Second", "ap-b");
        points.initWith(List.of(instance("a"), instance("b")));
        portals.initWith(List.of(first, second, Portal.create("b", "org", "Partners", "ap-b")));
        when(urls.getPortalUrlOfAnyEnvironment("b")).thenReturn("https://a.example.org/apim-portal/");

        assertConflict("b"); // Multi-tenant hosts must have a unique binding.
        installation.set(InstallationType.STANDALONE);
        assertConflict(null);
        assertConflict("unknown");
        assertConflict("a"); // No current URL registered for a.
        var binding = service.lookup(host, context, "b").binding().orElseThrow();
        assertThat(binding.context().getEnvironmentId()).isEqualTo("b");
        assertThat(binding.portal().orElseThrow().getId()).isEqualTo(second.getId());

        when(urls.getPortalUrlOfAnyEnvironment("b")).thenReturn("https://a.example.org:8443");
        assertConflict("b");
    }

    @Test
    void should_reject_conflicting_instance_ownership_even_with_an_enforced_environment() {
        installation.set(InstallationType.STANDALONE);
        when(urls.getPortalUrlOfAnyEnvironment("a")).thenReturn("https://a.example.org");
        var first = Portal.createDefault("a", "org", "First", "ap-a");
        var second = Portal.createDefault("b", "org", "Second", "ap-b");
        points.initWith(List.of(instance("a"), instance("b")));
        portals.initWith(List.of(first));
        assertConflict("a");
        portals.initWith(List.of(first, Portal.create("b", "org", "Dedicated", "ap-b")));
        assertConflict("a");
        portals.initWith(List.of(first, second, Portal.createDefault("a", "org", "Duplicate", "ap-a")));
        assertConflict("a");
        portals.initWith(List.of(first, second));
        points.initWith(List.of(instance("a"), instance("b"), instance("b")));
        assertConflict("a");
        points.initWith(List.of(instance("a"), shared("b")));
        assertConflict("a");
        points.initWith(List.of(instance("a"), instance("b")));
        environments.reset();
        environments.initWith(
            List.of(
                Environment.builder().id("a").organizationId("org").build(),
                Environment.builder().id("b").organizationId("foreign").build()
            )
        );
        portals.initWith(List.of(first, Portal.createDefault("b", "foreign", "Foreign", "ap-b")));
        assertConflict("a");
    }

    private void assertConflict(String environmentId) {
        var address = service.lookup(host, context, environmentId);
        assertThat(address.registered()).isTrue();
        assertThat(address.binding()).isEmpty();
    }

    private AccessPoint instance(String id) {
        return shared(id).toBuilder().target(AccessPoint.Target.PORTAL_INSTANCE).id("ap-" + id).build();
    }

    private AccessPoint shared(String id) {
        return AccessPoint.builder()
            .target(AccessPoint.Target.PORTAL)
            .referenceType(AccessPoint.ReferenceType.ENVIRONMENT)
            .referenceId(id)
            .host(host.value())
            .build();
    }
}
