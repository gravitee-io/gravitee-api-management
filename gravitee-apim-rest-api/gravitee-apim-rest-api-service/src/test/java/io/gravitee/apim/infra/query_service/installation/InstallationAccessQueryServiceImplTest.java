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
package io.gravitee.apim.infra.query_service.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.AccessPointCrudServiceInMemory;
import inmemory.AccessPointQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalUrlDomainService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.OrganizationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.ParameterService;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class InstallationAccessQueryServiceImplTest {

    public static final String ORGANIZATION_ID = "orga#id";
    public static final String DEFAULT_ORGANIZATION_ID = "DEFAULT";
    public static final String DEFAULT_ENVIRONMENT_ID = "DEFAULT";

    @Mock
    private InstallationTypeDomainService installationTypeDomainService;

    @Mock
    private AccessPointQueryService accessPointQueryService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private OrganizationService organizationService;

    @Mock
    private EnvironmentService environmentService;

    private MockEnvironment environment;
    private InstallationAccessQueryServiceImpl cut;

    @BeforeEach
    void setUp() {
        environment = new MockEnvironment();
        cut = new InstallationAccessQueryServiceImpl(
            environment,
            installationTypeDomainService,
            accessPointQueryService,
            parameterService,
            organizationService,
            environmentService
        );
        setValue("consoleApiUrl", null);
        setValue("portalApiUrl", null);
        setValue("managementProxyPath", "/management");
        setValue("portalProxyPath", "/portal");
    }

    @Test
    void should_read_the_portal_url_of_each_environment_without_the_request_memo() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        when(parameterService.findAll(eq(Key.PORTAL_URL), eq("env-1"), eq(ParameterReferenceType.ENVIRONMENT), any())).thenReturn(
            List.of("https://one.acme.io")
        );
        when(parameterService.findAll(eq(Key.PORTAL_URL), eq("env-2"), eq(ParameterReferenceType.ENVIRONMENT), any())).thenReturn(
            List.of("https://two.acme.io")
        );
        cut.afterPropertiesSet();

        assertThat(cut.getPortalUrlOfAnyEnvironment("env-1")).isEqualTo("https://one.acme.io");
        assertThat(cut.getPortalUrlOfAnyEnvironment("env-2")).isEqualTo("https://two.acme.io");
        verify(parameterService, never()).find(any(), eq(Key.PORTAL_URL), any(), any());
    }

    @Test
    void should_fall_back_to_the_default_portal_url_when_the_environment_never_stored_one() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        when(parameterService.findAll(eq(Key.PORTAL_URL), eq("env-1"), eq(ParameterReferenceType.ENVIRONMENT), any())).thenReturn(
            List.of()
        );
        cut.afterPropertiesSet();

        assertThat(cut.getPortalUrlOfAnyEnvironment("env-1"))
            .isEqualTo(InstallationAccessQueryService.DEFAULT_PORTAL_URL)
            .isEqualTo(cut.getPortalUrl("env-1"));
    }

    @Test
    void should_read_the_configured_portal_url_before_the_stored_one() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.setProperty("installation.standalone.portal.urls[0].envId", "env-1");
        environment.setProperty("installation.standalone.portal.urls[0].url", "https://configured.acme.io");
        cut.afterPropertiesSet();

        assertThat(cut.getPortalUrlOfAnyEnvironment("env-1")).isEqualTo("https://configured.acme.io");
        verifyNoInteractions(parameterService);
    }

    @Test
    void should_accept_the_default_portal_url_a_settings_save_sends_back_when_none_was_ever_stored() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        when(parameterService.findAll(eq(Key.PORTAL_URL), eq("env-1"), eq(ParameterReferenceType.ENVIRONMENT), any())).thenReturn(
            List.of()
        );
        cut.afterPropertiesSet();
        var portals = new PortalCrudServiceInMemory();
        var accessPoints = new AccessPointQueryServiceInMemory();
        var addresses = new PortalAddressDomainService(
            portals,
            accessPoints,
            new AccessPointCrudServiceInMemory(accessPoints),
            cut,
            new PortalUrlDomainService(cut),
            installationTypeDomainService
        );
        var sharedAccessPoint = addresses.sharedAccessPoint("env-1").orElseThrow();
        portals.initWith(List.of(Portal.createDefault("env-1", "org-1", "Developer Portal", sharedAccessPoint)));

        assertThatCode(() -> addresses.validatePortalUrl("env-1", cut.getPortalUrl("env-1"))).doesNotThrowAnyException();
    }

    @Test
    void should_read_the_generated_portal_host_template() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("portalGeneratedHost", "{portal-slug}.localhost");

        cut.afterPropertiesSet();

        assertThat(cut.getPortalHostTemplate()).hasValueSatisfying(template ->
            assertThat(template.hostFor("partners")).isEqualTo("partners.localhost")
        );
    }

    @Test
    void should_have_no_generated_portal_host_template_when_it_is_blank() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("portalGeneratedHost", "  ");

        cut.afterPropertiesSet();

        assertThat(cut.getPortalHostTemplate()).isEmpty();
    }

    @Test
    void should_refuse_to_start_with_an_invalid_generated_portal_host_template() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("portalGeneratedHost", "https://{portal-slug}.example.com");

        assertThatThrownBy(() -> cut.afterPropertiesSet()).isInstanceOf(
            InstallationAccessQueryServiceImpl.InvalidInstallationUrlException.class
        );
    }

    @Test
    void should_ignore_the_generated_portal_host_template_on_a_multi_tenant_installation() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        setValue("portalGeneratedHost", "{portal-slug}.localhost");

        cut.afterPropertiesSet();

        assertThat(cut.getPortalHostTemplate()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_api_url_is_malformed() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("consoleApiUrl", "wrong");

        assertThatThrownBy(() -> cut.afterPropertiesSet()).isInstanceOf(
            InstallationAccessQueryServiceImpl.InvalidInstallationUrlException.class
        );
    }

    @Test
    void should_retrieve_default_urls_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        OrganizationEntity anyOrga = new OrganizationEntity();
        anyOrga.setId("any");
        when(organizationService.findAll()).thenReturn(Set.of(anyOrga));
        EnvironmentEntity anyEnv = new EnvironmentEntity();
        anyEnv.setId("any");
        when(environmentService.findAllOrInitialize()).thenReturn(Set.of(anyEnv));
        cut.afterPropertiesSet();
        assertThat(cut.getConsoleUrls()).containsOnly("http://localhost:4000");

        assertThat(cut.getPortalUrls()).containsOnly("http://localhost:4100");
    }

    @Test
    void should_retrieve_parameter_urls_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        OrganizationEntity anyOrga = new OrganizationEntity();
        anyOrga.setId("any");
        when(organizationService.findAll()).thenReturn(Set.of(anyOrga));
        EnvironmentEntity anyEnv = new EnvironmentEntity();
        anyEnv.setId("any");
        when(environmentService.findAllOrInitialize()).thenReturn(Set.of(anyEnv));
        when(parameterService.find(any(), eq(Key.MANAGEMENT_URL), eq("any"), eq(ParameterReferenceType.ORGANIZATION))).thenReturn(
            "http://custom_console_url"
        );
        when(parameterService.find(any(), eq(Key.PORTAL_URL), eq("any"), eq(ParameterReferenceType.ENVIRONMENT))).thenReturn(
            "http://custom_portal_url"
        );
        cut.afterPropertiesSet();
        assertThat(cut.getConsoleUrls()).containsOnly("http://custom_console_url");

        assertThat(cut.getPortalUrls()).containsOnly("http://custom_portal_url");
    }

    @Test
    void should_retrieve_default_urls_for_DEFAULT_organization_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getConsoleUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://localhost:4000");
        assertThat(cut.getConsoleUrls(DEFAULT_ORGANIZATION_ID)).containsOnly("http://localhost:4000");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ENVIRONMENT_ID)).isNull();
        assertThat(cut.getPortalUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://localhost:4100");
        assertThat(cut.getPortalUrls(DEFAULT_ENVIRONMENT_ID)).containsOnly("http://localhost:4100");
    }

    @Test
    void should_retrieve_parameter_urls_for_DEFAULT_organization_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        when(
            parameterService.find(any(), eq(Key.MANAGEMENT_URL), eq(DEFAULT_ORGANIZATION_ID), eq(ParameterReferenceType.ORGANIZATION))
        ).thenReturn("http://custom_console_url");
        when(
            parameterService.find(any(), eq(Key.PORTAL_URL), eq(DEFAULT_ENVIRONMENT_ID), eq(ParameterReferenceType.ENVIRONMENT))
        ).thenReturn("http://custom_portal_url");
        cut.afterPropertiesSet();

        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getConsoleUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://custom_console_url");
        assertThat(cut.getConsoleUrls(DEFAULT_ORGANIZATION_ID)).containsOnly("http://custom_console_url");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ENVIRONMENT_ID)).isNull();
        assertThat(cut.getPortalUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://custom_portal_url");
        assertThat(cut.getPortalUrls(DEFAULT_ENVIRONMENT_ID)).containsOnly("http://custom_portal_url");
    }

    @Test
    void should_retrieve_default_urls_for_any_organization_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl("any")).isNull();
        assertThat(cut.getConsoleUrl("any")).isEqualTo("http://localhost:4000");
        assertThat(cut.getConsoleUrls("any")).containsOnly("http://localhost:4000");
        assertThat(cut.getPortalAPIUrl("any")).isNull();
        assertThat(cut.getPortalUrl("any")).isEqualTo("http://localhost:4100");
        assertThat(cut.getPortalUrls("any")).containsOnly("http://localhost:4100");
    }

    @Test
    void should_retrieve_parameter_urls_for_any_organization_when_installation_is_not_multi_tenant_but_without_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        when(parameterService.find(any(), eq(Key.MANAGEMENT_URL), eq("any"), eq(ParameterReferenceType.ORGANIZATION))).thenReturn(
            "http://custom_console_url"
        );
        when(parameterService.find(any(), eq(Key.PORTAL_URL), eq("any"), eq(ParameterReferenceType.ENVIRONMENT))).thenReturn(
            "http://custom_portal_url"
        );
        cut.afterPropertiesSet();

        assertThat(cut.getConsoleAPIUrl("any")).isNull();
        assertThat(cut.getConsoleUrl("any")).isEqualTo("http://custom_console_url");
        assertThat(cut.getConsoleUrls("any")).containsOnly("http://custom_console_url");
        assertThat(cut.getPortalAPIUrl("any")).isNull();
        assertThat(cut.getPortalUrl("any")).isEqualTo("http://custom_portal_url");
        assertThat(cut.getPortalUrls("any")).containsOnly("http://custom_portal_url");
    }

    @Test
    void should_build_url_for_DEFAULT_organization_when_installation_is_not_multi_tenant() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("installation.standalone.console.url", "http://console.url");
        environment.withProperty("installation.standalone.portal.url", "http://portal.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getPortalAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getConsoleUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://console.url");
        assertThat(cut.getConsoleUrls(DEFAULT_ORGANIZATION_ID)).containsOnly("http://console.url");
        assertThat(cut.getPortalUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://portal.url");
        assertThat(cut.getPortalUrls(DEFAULT_ORGANIZATION_ID)).containsOnly("http://portal.url");
    }

    @Test
    void should_build_gamma_url_from_gamma_console_configuration_when_installation_is_not_multi_tenant() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("installation.standalone.gamma-console.url", "http://gamma.url");

        cut.afterPropertiesSet();

        assertThat(cut.getGammaUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://gamma.url");
        assertThat(cut.getGammaUrls(DEFAULT_ORGANIZATION_ID)).containsOnly("http://gamma.url");
        assertThat(cut.findGammaUrl(DEFAULT_ORGANIZATION_ID)).contains("http://gamma.url");
    }

    @Test
    void should_not_find_a_gamma_url_when_nothing_configures_one() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);

        cut.afterPropertiesSet();

        assertThat(cut.getGammaUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo(InstallationAccessQueryService.DEFAULT_GAMMA_URL);
        assertThat(cut.findGammaUrl(DEFAULT_ORGANIZATION_ID)).isEmpty();
    }

    @Test
    void should_find_the_gamma_url_an_organization_configured_even_when_it_is_the_default_one() {
        // getGammaUrl cannot tell these apart -- it hands the default to everyone -- which is why findGammaUrl exists.
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("installation.standalone.gamma-console.url", InstallationAccessQueryService.DEFAULT_GAMMA_URL);

        cut.afterPropertiesSet();

        assertThat(cut.findGammaUrl(DEFAULT_ORGANIZATION_ID)).contains(InstallationAccessQueryService.DEFAULT_GAMMA_URL);
    }

    @Test
    void should_use_console_api_url_when_installation_is_not_multi_tenant_and_console_url_is_defined() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("consoleApiUrl", "http://console.api.url");
        setValue("portalApiUrl", "http://console.api.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://console.api.url/management");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://console.api.url/portal");
    }

    @Test
    void should_use_api_url_when_installation_is_not_multi_tenant_and_console_and_portal_urls_are_not_defined() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        setValue("consoleApiUrl", "http://api.url");
        setValue("portalApiUrl", "http://api.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://api.url/management");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://api.url/portal");
    }

    @Test
    void should_urls_when_installation_is_not_multi_tenant() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("installation.standalone.console.urls[0].orgId", "orgId");
        environment.withProperty("installation.standalone.console.urls[0].url", "http://orgId.console.url");
        environment.withProperty("installation.standalone.console.urls[1].orgId", "orgId1");
        environment.withProperty("installation.standalone.console.urls[1].url", "http://orgId1.console.url");
        environment.withProperty("installation.standalone.portal.urls[0].envId", "envId");
        environment.withProperty("installation.standalone.portal.urls[0].url", "http://envId.portal.url");
        environment.withProperty("installation.standalone.portal.urls[1].envId", "envId1");
        environment.withProperty("installation.standalone.portal.urls[1].url", "http://envId1.portal.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getPortalAPIUrl(DEFAULT_ORGANIZATION_ID)).isNull();
        assertThat(cut.getConsoleUrl("orgId")).isEqualTo("http://orgId.console.url");
        assertThat(cut.getConsoleUrls("orgId")).containsOnly("http://orgId.console.url");
        assertThat(cut.getConsoleUrl("orgId1")).isEqualTo("http://orgId1.console.url");
        assertThat(cut.getConsoleUrls("orgId1")).containsOnly("http://orgId1.console.url");
        assertThat(cut.getPortalUrl("envId")).isEqualTo("http://envId.portal.url");
        assertThat(cut.getPortalUrls("envId")).containsOnly("http://envId.portal.url");
        assertThat(cut.getPortalUrl("envId1")).isEqualTo("http://envId1.portal.url");
        assertThat(cut.getPortalUrls("envId1")).containsOnly("http://envId1.portal.url");
    }

    @Test
    void should_build_gamma_urls_from_gamma_console_configuration_when_installation_is_not_multi_tenant() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("installation.standalone.gamma-console.urls[0].orgId", "orgId");
        environment.withProperty("installation.standalone.gamma-console.urls[0].url", "http://orgId.gamma.url");
        environment.withProperty("installation.standalone.gamma-console.urls[1].orgId", "orgId1");
        environment.withProperty("installation.standalone.gamma-console.urls[1].url", "http://orgId1.gamma.url");

        cut.afterPropertiesSet();

        assertThat(cut.getGammaUrl("orgId")).isEqualTo("http://orgId.gamma.url");
        assertThat(cut.getGammaUrls("orgId")).containsOnly("http://orgId.gamma.url");
        assertThat(cut.getGammaUrl("orgId1")).isEqualTo("http://orgId1.gamma.url");
        assertThat(cut.getGammaUrls("orgId1")).containsOnly("http://orgId1.gamma.url");
    }

    @Test
    void should_do_nothing_when_installation_is_multi_tenant() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        cut.afterPropertiesSet();
        String consoleAPIUrl = cut.getConsoleAPIUrl(ORGANIZATION_ID);
        assertThat(consoleAPIUrl).isNull(); // Because no urls added to the local map
    }

    @Test
    void should_use_legacy_api_urls_when_installation_is_not_multi_tenant_and_no_installation_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("console.api.url", "http://api.url/path/management");
        environment.withProperty("console.ui.url", "http://console.url");
        environment.withProperty("console.portal.url", "http://portal.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleApiPath()).isEqualTo("/path/management");
        assertThat(cut.getPortalApiPath()).isEqualTo("/portal");
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://api.url/path/management");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://api.url/portal");
        assertThat(cut.getConsoleUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://console.url");
        assertThat(cut.getPortalUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://portal.url");
    }

    @Test
    void should_use_parameter_key_api_urls_when_installation_is_not_multi_tenant_and_no_installation_configuration() {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(false);
        environment.withProperty("console.api.url", "http://api.url/path/management");
        environment.withProperty("management.url", "http://console.url");
        environment.withProperty("portal.url", "http://portal.url");

        cut.afterPropertiesSet();
        assertThat(cut.getConsoleApiPath()).isEqualTo("/path/management");
        assertThat(cut.getPortalApiPath()).isEqualTo("/portal");
        assertThat(cut.getConsoleAPIUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://api.url/path/management");
        assertThat(cut.getPortalAPIUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://api.url/portal");
        assertThat(cut.getConsoleUrl(DEFAULT_ORGANIZATION_ID)).isEqualTo("http://console.url");
        assertThat(cut.getPortalUrl(DEFAULT_ENVIRONMENT_ID)).isEqualTo("http://portal.url");
    }

    private void setValue(final String field, final Object value) {
        try {
            Field heightField = cut.getClass().getDeclaredField(field);
            heightField.setAccessible(true);
            heightField.set(cut, value);
        } catch (Exception e) {
            fail(String.format("Unable to set value '%s' on field '%s'", value, field), e);
        }
    }
}
