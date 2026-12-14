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
package io.gravitee.rest.api.portal.rest.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import inmemory.AccessPointQueryServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.InstallationTypeDomainServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.installation.model.InstallationType;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class PortalUiRoutingResourceTest extends AbstractResourceTest {

    private static final String TEST_HOST = "X-Test-Public-Host";
    private static final String HOST = "portal.acme.io:8443";
    private static final String PATH = "X-Portal-Original-Path";
    private static final String ACCEL = "X-Accel-Redirect";

    @Autowired
    private AccessPointQueryServiceInMemory points;

    @Autowired
    private EnvironmentCrudServiceInMemory environments;

    @Autowired
    private InstallationTypeDomainServiceInMemory installation;

    @Autowired
    private InstallationAccessQueryService urls;

    @Autowired
    private ParametersQueryServiceInMemory parameters;

    @Autowired
    private PortalCrudServiceInMemory portals;

    @Override
    protected String contextPath() {
        return "";
    }

    @Override
    protected void decorate(ResourceConfig config) {
        super.decorate(config);
        // The JDK client controls Host. Simulate virtual hosts only in this test container.
        config.register(
            (ContainerRequestFilter) request -> {
                var host = request.getHeaderString(TEST_HOST);
                if (host != null) {
                    request.getHeaders().putSingle("Host", host);
                }
                GraviteeContext.fromExecutionContext(new ExecutionContext("org", "env"));
            }
        );
    }

    @BeforeEach
    void setUpPortal() {
        installation.set(InstallationType.MULTI_TENANT);
        environments.initWith(List.of(Environment.builder().id("env").organizationId("org").build()));
        points.initWith(List.of(point(AccessPoint.Target.PORTAL)));
        parameters.initWith(List.of(setting(Key.PORTAL_NEXT_ACCESS_ENABLED, true), setting(Key.PORTAL_NEXT_DEFAULT_AT_ROOT, true)));
    }

    @AfterEach
    void resetPortal() {
        points.reset();
        environments.reset();
        parameters.reset();
        portals.reset();
        installation.reset();
        reset(urls);
    }

    @Test
    void should_use_the_actual_http_host_and_port_without_forwarded_headers() {
        var authority = root().getUri().getRawAuthority();
        points.initWith(List.of(point(AccessPoint.Target.PORTAL).toBuilder().host(authority).build()));
        assertTarget(root().path("ui/_routing").request().header(PATH, "/").get(), "next/index.html");
    }

    @ParameterizedTest
    @CsvSource(
        {
            "/, next/index.html",
            "/catalog/api/123, next/index.html",
            "/auth/login/callback, next/index.html",
            "/next, next/prefixed/index.html",
            "/next/catalog/api/123, next/prefixed/index.html",
            "/next/assets/config.json, next/config.json",
            "/assets/config.json, next/config.json",
            "/oauth2-redirect.html, next/oauth2-redirect.html",
            "/next/oauth2-redirect.html, next/oauth2-redirect.html",
            "/build.json, next/build.json",
            "/classic/catalog, classic/index.html",
            "/classic/assets/config.json, classic/config.json",
        }
    )
    void should_select_fixed_targets_for_get_and_head(String path, String target) {
        assertTarget(request(HOST, path).get(), target);
        assertTarget(request(HOST, path).head(), target);
    }

    @Test
    void should_ignore_query_and_forwarded_context_and_reevaluate_the_preference() {
        parameters.initWith(List.of(setting(Key.PORTAL_NEXT_ACCESS_ENABLED, true)));
        var response = root()
            .path("ui/_routing")
            .queryParam("environmentId", "other")
            .request()
            .header(TEST_HOST, HOST)
            .header(PATH, "/")
            .header("X-Forwarded-Host", "other.acme.io")
            .get();
        assertTarget(response, "default/index.html");
        parameters.define(setting(Key.PORTAL_NEXT_DEFAULT_AT_ROOT, false));
        assertTarget(request("PORTAL.ACME.IO.:8443", "/").get(), "classic/index.html");
        assertTarget(request(HOST, "/next/").get(), "next/prefixed/index.html");
    }

    @Test
    void should_gate_every_next_entry_when_access_is_disabled() {
        parameters.initWith(List.of(setting(Key.PORTAL_NEXT_ACCESS_ENABLED, false), setting(Key.PORTAL_NEXT_DEFAULT_AT_ROOT, true)));
        assertTarget(request(HOST, "/").get(), "classic/index.html");
        for (var path : List.of("/next", "/next/", "/next/build.json", "/next/assets/config.json", "/next/oauth2-redirect.html")) {
            assertError(request(HOST, path).get(), 404);
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "relative",
            "//external",
            "https://other.io",
            "/../x",
            "/a/./b",
            "/a//b",
            "/a\\b",
            "/%2e%2e",
            "/%252e",
            "/x?code=secret",
            "/x#fragment",
            "/next/..",
            "/x;y",
        }
    )
    void should_reject_ambiguous_paths(String path) {
        assertError(request(HOST, path).get(), 400);
    }

    @Test
    void should_require_a_single_path() {
        assertError(root().path("ui/_routing").request().header(TEST_HOST, HOST).get(), 400);
        assertError(request(HOST, "/").header(PATH, "/next/").get(), 400);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "https://portal.acme.io",
            "user@portal.acme.io",
            "portal..acme.io",
            "portal.acme.io:65536",
            "portal.acme.io:0",
            "a.example,b.example",
            "[:::]",
        }
    )
    void should_reject_malformed_hosts(String host) {
        assertError(request(host, "/").get(), 400);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/_portal-internal/next/index.html",
            "/portal/ui/_routing",
            "/static-classic/app.js",
            "/next/static-next/main.js",
            "/assets/unknown",
            "/icons/missing.svg",
            "/next/assets/foo.png",
            "/missing.css",
            "/missing.json",
        }
    )
    void should_never_resolve_an_internal_or_static_file_as_an_application(String path) {
        assertError(request(HOST, path).get(), 404);
    }

    @Test
    void should_not_accept_a_referer_or_api_host_in_place_of_a_registered_portal() {
        assertError(request("unknown.acme.io", "/").header("Referer", "https://" + HOST + "/").get(), 404);
        points.reset();
        points.initWith(List.of(point(AccessPoint.Target.PORTAL_API)));
        assertError(request(HOST, "/").get(), 404);
    }

    @Test
    void should_reject_ambiguous_or_mismatched_contexts() {
        points.initWith(
            List.of(point(AccessPoint.Target.PORTAL), point(AccessPoint.Target.PORTAL).toBuilder().referenceId("other").build())
        );
        assertError(request(HOST, "/").get(), 404);
        environments.reset();
        environments.initWith(List.of(Environment.builder().id("env").organizationId("other-org").build()));
        points.reset();
        points.initWith(List.of(point(AccessPoint.Target.PORTAL)));
        assertError(request(HOST, "/").get(), 404);
    }

    @Test
    void should_keep_additional_portals_on_next_and_verify_their_ownership() {
        points.reset();
        points.initWith(List.of(point(AccessPoint.Target.PORTAL_INSTANCE)));
        parameters.initWith(List.of(setting(Key.PORTAL_NEXT_ACCESS_ENABLED, true), setting(Key.PORTAL_NEXT_DEFAULT_AT_ROOT, false)));
        portals.initWith(List.of(Portal.create("env", "org", "Partners", "point")));
        assertTarget(request(HOST, "/").get(), "next/index.html");
        parameters.reset();
        assertError(request(HOST, "/").get(), 404);
        parameters.define(setting(Key.PORTAL_NEXT_ACCESS_ENABLED, true));
        portals.reset();
        portals.initWith(List.of(Portal.create("other", "org", "Partners", "point")));
        assertError(request(HOST, "/").get(), 404);
    }

    @Test
    void should_accept_a_configured_standalone_address_and_fail_closed_on_lookup_errors() {
        installation.reset();
        points.reset();
        when(urls.getPortalUrlOfAnyEnvironment("env"))
            .thenReturn("https://" + HOST + "/apim-portal/")
            .thenThrow(new TechnicalManagementException("internal details"));
        assertTarget(request(HOST, "/").get(), "next/index.html");
        assertError(request(HOST, "/").get(), 503);
    }

    @Test
    void should_only_disambiguate_a_registered_standalone_address_with_the_environment_hint() {
        assertError(request(HOST, "/").header("X-Portal-Environment-Id", "other").get(), 404);
        installation.reset();
        points.reset();
        environments.initWith(List.of(Environment.builder().id("other").organizationId("org").build()));
        when(urls.getPortalUrlOfAnyEnvironment("env")).thenReturn("https://" + HOST);
        when(urls.getPortalUrlOfAnyEnvironment("other")).thenReturn("https://" + HOST);
        assertError(request(HOST, "/").get(), 404);
        assertTarget(request(HOST, "/").header("X-Portal-Environment-Id", "env").get(), "next/index.html");
        assertError(request("unknown.example.org", "/").header("X-Portal-Environment-Id", "env").get(), 404);
    }

    @Test
    void should_use_the_enforced_standalone_environment_on_a_shared_portal_address() {
        installation.set(InstallationType.STANDALONE);
        environments.initWith(List.of(Environment.builder().id("other").organizationId("org").build()));
        points.initWith(
            List.of(
                point(AccessPoint.Target.PORTAL_INSTANCE),
                point(AccessPoint.Target.PORTAL_INSTANCE).toBuilder().id("other-point").referenceId("other").build()
            )
        );
        portals.initWith(
            List.of(Portal.createDefault("env", "org", "First", "point"), Portal.createDefault("other", "org", "Second", "other-point"))
        );
        when(urls.getPortalUrlOfAnyEnvironment("env")).thenReturn("https://" + HOST);
        when(urls.getPortalUrlOfAnyEnvironment("other")).thenReturn("https://" + HOST);

        assertError(request(HOST, "/").get(), 404);
        assertError(request(HOST, "/").header("X-Portal-Environment-Id", "unknown").get(), 404);
        assertTarget(request(HOST, "/").header("X-Portal-Environment-Id", "env").get(), "next/index.html");
        assertTarget(request(HOST, "/assets/config.json").header("X-Portal-Environment-Id", "env").get(), "next/config.json");
    }

    @Test
    void should_not_expose_a_write_operation() {
        var response = request(HOST, "/").method("POST");
        assertThat(response.getStatus()).isEqualTo(405);
        assertThat(response.getHeaderString(ACCEL)).isNull();
    }

    private Invocation.Builder request(String host, String path) {
        return root().path("ui/_routing").request().header(TEST_HOST, host).header(PATH, path);
    }

    private static AccessPoint point(AccessPoint.Target target) {
        return AccessPoint.builder()
            .id("point")
            .target(target)
            .referenceId("env")
            .referenceType(AccessPoint.ReferenceType.ENVIRONMENT)
            .host(HOST)
            .build();
    }

    private static Parameter setting(Key key, boolean value) {
        return Parameter.builder().key(key.key()).value(Boolean.toString(value)).build();
    }

    private static void assertTarget(Response response, String target) {
        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getHeaderString(ACCEL)).isEqualTo("/_portal-internal/" + target);
        assertThat(response.getHeaderString("Cache-Control")).isEqualTo("private, no-store");
        assertThat(response.hasEntity()).isFalse();
        assertThat(response.getLocation()).isNull();
    }

    private static void assertError(Response response, int status) {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getHeaderString(ACCEL)).isNull();
        assertThat(response.getHeaderString("Cache-Control")).isEqualTo("private, no-store");
        assertThat(response.hasEntity()).isFalse();
    }
}
