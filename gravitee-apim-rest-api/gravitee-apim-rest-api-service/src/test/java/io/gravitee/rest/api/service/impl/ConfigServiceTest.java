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

import static io.gravitee.rest.api.model.parameters.Key.ALERT_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.API_LABELS_DICTIONARY;
import static io.gravitee.rest.api.model.parameters.Key.API_PRODUCT_PRIMARY_OWNER_MODE;
import static io.gravitee.rest.api.model.parameters.Key.APPLICATION_DEFAULT_APPLICATION_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.APPLICATION_TYPE_SIMPLE_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.COMPANY_NAME;
import static io.gravitee.rest.api.model.parameters.Key.CONSOLE_AUTHENTICATION_LOCALLOGIN_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.CONSOLE_SCHEDULER_NOTIFICATIONS;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_BRANDED_SENDERS;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_FROM;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_HOST;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PASSWORD;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PORT;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PROPERTIES_AUTH_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PROPERTIES_SSL_TRUST;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PROPERTIES_STARTTLS_ENABLE;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_PROTOCOL;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_SUBJECT;
import static io.gravitee.rest.api.model.parameters.Key.EMAIL_USERNAME;
import static io.gravitee.rest.api.model.parameters.Key.LIVE_SESSIONS_MAX_DURATION;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_AUDIT_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_AUDIT_TRAIL_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_DEFAULT_MAX_DURATION;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_COUNT_DEFAULT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_COUNT_LIMIT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_DEFAULT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_LIMIT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_TEMPORAL_DEFAULT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_MESSAGE_SAMPLING_TEMPORAL_LIMIT;
import static io.gravitee.rest.api.model.parameters.Key.LOGGING_USER_DISPLAYED;
import static io.gravitee.rest.api.model.parameters.Key.OPEN_API_DOC_TYPE_SWAGGER_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_ANALYTICS_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_INVITATIONS_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_TRANSFER_OWNERSHIP_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_SEARCH_FUZZY;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_SKIP_LOGIN_WITH_SINGLE_IDP_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_SCHEDULER_NOTIFICATIONS;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_URL;
import static io.gravitee.rest.api.model.parameters.Key.USER_GROUP_REQUIRED_ENABLED;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.AccessPointQueryServiceInMemory;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.exception.SeveralPortalsInEnvironmentException;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.KeyScope;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.settings.BrandedSenderConfig;
import io.gravitee.rest.api.model.settings.BrandedSenders;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.ConsoleSettingsEntity;
import io.gravitee.rest.api.model.settings.Email;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.Logging;
import io.gravitee.rest.api.model.settings.PortalConfigEntity;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.model.settings.UserGroup;
import io.gravitee.rest.api.model.settings.logging.MessageSampling;
import io.gravitee.rest.api.service.NewsletterService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.ReCaptchaService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.DefaultApplicationCreationLockedException;
import io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException;
import io.gravitee.rest.api.service.validator.SenderSettingsValidator;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class ConfigServiceTest {

    private static final String INHERITED_FROM = "noreply@platform.example";

    @InjectMocks
    private ConfigServiceImpl configService = new ConfigServiceImpl();

    @Mock
    private ParameterService mockParameterService;

    @Mock
    private ReCaptchaService reCaptchaService;

    @Mock
    private ConfigurableEnvironment environment;

    @Spy
    private SenderSettingsValidator senderSettingsValidator = new SenderSettingsValidator();

    @Mock
    private NewsletterService newsletterService;

    @Mock
    private InstallationAccessQueryService installationAccessQueryService;

    @Mock
    private AccessPointQueryService accessPointQueryService;

    @Mock
    private DefaultPortalDomainService defaultPortalDomainService;

    @Mock
    private PortalAddressDomainService portalAddressDomainService;

    @Mock
    private DefaultApplicationCreationPolicy defaultApplicationCreationPolicy;

    @Mock
    private BrandedSenderPolicy brandedSenderPolicy;

    @BeforeEach
    public void setup() {
        GraviteeContext.cleanContext();
        Mockito.reset(mockParameterService);
    }

    @AfterEach
    public void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void shouldGetPortalSettings() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(Key.PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED.key(), singletonList("true"));
        params.put(Key.PORTAL_SCHEDULER_NOTIFICATIONS.key(), singletonList("11"));
        params.put(Key.PORTAL_ANALYTICS_ENABLED.key(), singletonList("true"));
        params.put(Key.OPEN_API_DOC_TYPE_SWAGGER_ENABLED.key(), singletonList("true"));
        params.put(Key.API_LABELS_DICTIONARY.key(), Arrays.asList("label1", "label2"));
        params.put(Key.API_PRODUCT_PRIMARY_OWNER_MODE.key(), singletonList("GROUP"));
        params.put(Key.LOGGING_MESSAGE_SAMPLING_COUNT_LIMIT.key(), singletonList("100"));
        params.put(LOGGING_MESSAGE_SAMPLING_COUNT_DEFAULT.key(), singletonList("10"));
        params.put(Key.LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_LIMIT.key(), singletonList("0.5"));
        params.put(LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_DEFAULT.key(), singletonList("0.01"));
        params.put(Key.LOGGING_MESSAGE_SAMPLING_TEMPORAL_LIMIT.key(), singletonList("PT1S"));
        params.put(PORTAL_NEXT_SEARCH_FUZZY.key(), singletonList("true"));
        params.put(Key.PLAN_SECURITY_APIKEY_CUSTOM_REUSE_ALLOWED.key(), singletonList("true"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(params);
        when(reCaptchaService.getSiteKey()).thenReturn("my-site-key");
        when(reCaptchaService.isEnabled()).thenReturn(true);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings).isNotNull();
        assertThat(portalSettings.getAuthentication().getForceLogin().isEnabled()).as("force login").isEqualTo(true);
        assertThat(portalSettings.getScheduler().getNotificationsInSeconds()).as("scheduler notifications").isEqualTo(Integer.valueOf(11));
        assertThat(portalSettings.getPortal().getAnalytics().isEnabled()).as("analytics").isEqualTo(Boolean.TRUE);
        assertThat(portalSettings.getReCaptcha().getSiteKey()).as("recaptcha siteKey").isEqualTo("my-site-key");
        assertThat(portalSettings.getReCaptcha().getEnabled()).as("recaptcha enabled").isEqualTo(Boolean.TRUE);
        assertThat(portalSettings.getPlan().getSecurity().getKeyless().isEnabled()).as("plan security keyless").isEqualTo(Boolean.TRUE);
        assertThat(portalSettings.getPlan().getSecurity().getCustomApiKeyReuse().isEnabled())
            .as("plan security custom api key reuse")
            .isTrue();
        assertThat(portalSettings.getOpenAPIDocViewer().getOpenAPIDocType().getSwagger().isEnabled())
            .as("open api swagger enabled")
            .isEqualTo(Boolean.TRUE);
        assertThat(portalSettings.getOpenAPIDocViewer().getOpenAPIDocType().getDefaultType())
            .as("open api swagger default")
            .isEqualTo("Swagger");
        assertThat(portalSettings.getApi().getLabelsDictionary().size()).as("api labels").isEqualTo(2);
        assertThat(portalSettings.getApiProduct().getPrimaryOwnerMode()).as("api product primary owner mode").isEqualTo("GROUP");
        assertThat(portalSettings.getCors().getExposedHeaders().size()).as("cors exposed headers").isEqualTo(2);
        assertThat(portalSettings.getApi().getLabelsDictionary()).as("api labels").hasSize(2);
        assertThat(portalSettings.getCors().getExposedHeaders()).as("cors exposed headers").hasSize(2);
        assertThat(portalSettings.getLogging().getMessageSampling().getCount().getLimit()).as("sampling count").isEqualTo(100);
        assertThat(portalSettings.getLogging().getMessageSampling().getCount().getDefaultValue()).as("sampling count").isEqualTo(10);
        assertThat(portalSettings.getLogging().getMessageSampling().getProbabilistic().getLimit())
            .as("sampling probabilistic")
            .isEqualTo(0.5);
        assertThat(portalSettings.getLogging().getMessageSampling().getProbabilistic().getDefaultValue())
            .as("sampling probabilistic")
            .isEqualTo(0.01);
        assertThat(portalSettings.getLogging().getMessageSampling().getTemporal().getLimit()).as("sampling temporal").isEqualTo("PT1S");
        assertThat(portalSettings.getPortalNext().getCatalog().getFuzzySearch().isEnabled())
            .as("portal next catalog fuzzy search")
            .isTrue();
    }

    @Test
    void shouldGetPortalSettingsFromEnvVar() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(Key.PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED.key(), singletonList("true"));
        params.put(Key.API_LABELS_DICTIONARY.key(), List.of("label1"));
        params.put(Key.PORTAL_SCHEDULER_NOTIFICATIONS.key(), singletonList("11"));
        params.put(Key.PORTAL_ANALYTICS_ENABLED.key(), singletonList("true"));
        params.put(Key.OPEN_API_DOC_TYPE_SWAGGER_ENABLED.key(), singletonList("true"));
        params.put(Key.PORTAL_HTTP_CORS_EXPOSED_HEADERS.key(), singletonList("OnlyOneHeader"));
        params.put(LOGGING_MESSAGE_SAMPLING_COUNT_LIMIT.key(), singletonList("100"));
        params.put(LOGGING_MESSAGE_SAMPLING_COUNT_DEFAULT.key(), singletonList("10"));
        params.put(LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_LIMIT.key(), singletonList("0.5"));
        params.put(LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_DEFAULT.key(), singletonList("0.01"));
        params.put(LOGGING_MESSAGE_SAMPLING_TEMPORAL_LIMIT.key(), singletonList("PT1S"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(params);

        lenient().when(mockParameterService.isSystemConfigured(Key.PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED)).thenReturn(true);
        lenient().when(mockParameterService.isSystemConfigured(Key.API_LABELS_DICTIONARY)).thenReturn(true);
        lenient().when(mockParameterService.isSystemConfigured(Key.PORTAL_SCHEDULER_NOTIFICATIONS)).thenReturn(true);
        lenient().when(mockParameterService.isSystemConfigured(Key.PORTAL_ANALYTICS_ENABLED)).thenReturn(true);
        lenient().when(mockParameterService.isSystemConfigured(Key.OPEN_API_DOC_TYPE_SWAGGER_ENABLED)).thenReturn(true);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings).isNotNull();
        assertThat(portalSettings.getAuthentication().getForceLogin().isEnabled()).as("force login").isTrue();
        assertThat(portalSettings.getApi().getLabelsDictionary()).containsExactly("label1");
        assertThat(portalSettings.getScheduler().getNotificationsInSeconds()).isEqualTo(11);
        assertThat(portalSettings.getPortal().getAnalytics().isEnabled()).as("analytics").isTrue();
        assertThat(portalSettings.getOpenAPIDocViewer().getOpenAPIDocType().getSwagger().isEnabled())
            .as("open api swagger enabled")
            .isTrue();
        assertThat(portalSettings.getCors().getExposedHeaders()).containsExactly("OnlyOneHeader");
        List<String> readonlyMetadata = portalSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY);
        assertThat(readonlyMetadata)
            .hasSize(5)
            .containsExactlyInAnyOrder(
                PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED.key(),
                API_LABELS_DICTIONARY.key(),
                PORTAL_SCHEDULER_NOTIFICATIONS.key(),
                PORTAL_ANALYTICS_ENABLED.key(),
                OPEN_API_DOC_TYPE_SWAGGER_ENABLED.key()
            );
        assertThat(portalSettings.getLogging().getMessageSampling().getCount().getLimit()).as("sampling count limit").isEqualTo(100);
        assertThat(portalSettings.getLogging().getMessageSampling().getCount().getDefaultValue())
            .as("sampling count default")
            .isEqualTo(10);
        assertThat(portalSettings.getLogging().getMessageSampling().getProbabilistic().getLimit())
            .as("sampling probabilistic limit")
            .isEqualTo(0.5);
        assertThat(portalSettings.getLogging().getMessageSampling().getProbabilistic().getDefaultValue())
            .as("sampling probabilistic default")
            .isEqualTo(0.01);
        assertThat(portalSettings.getLogging().getMessageSampling().getTemporal().getLimit())
            .as("sampling temporal limit")
            .isEqualTo("PT1S");
    }

    @Test
    void shouldMarkBrandedSendersReadonlyWhenConfiguredAsNativeYamlList() {
        // Whether a value is system-configured (native yaml list or flat form) is ParameterService's call.
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());
        lenient().when(mockParameterService.isSystemConfigured(Key.EMAIL_BRANDED_SENDERS)).thenReturn(true);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY)).contains(Key.EMAIL_BRANDED_SENDERS.key());
    }

    @Test
    void shouldNotMarkBrandedSendersReadonlyWhenNotConfigured() {
        // A present-but-invalid config is not system-configured; the field must stay editable rather than being
        // locked on a value that is not actually in effect.
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());
        lenient().when(mockParameterService.isSystemConfigured(Key.EMAIL_BRANDED_SENDERS)).thenReturn(false);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        List<String> readonly = portalSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY);
        assertThat(readonly == null ? List.<String>of() : readonly).doesNotContain(Key.EMAIL_BRANDED_SENDERS.key());
    }

    @ParameterizedTest
    @CsvSource(
        {
            // systemConfigured, envOverride, expectedInherited
            "false, false, true", // no valid system value and no environment override -> inherited from the organization
            "false, true, false", // an environment-level override exists -> the environment's own value, not inherited
            "true, false, false", // a valid system value is in effect -> comes from system, not inherited
        }
    )
    void shouldFlagBrandedSendersInheritedFromSystemAndEnvOverride(
        boolean systemConfigured,
        boolean envOverride,
        boolean expectedInherited
    ) {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());
        lenient().when(mockParameterService.isSystemConfigured(Key.EMAIL_BRANDED_SENDERS)).thenReturn(systemConfigured);
        when(mockParameterService.existsOnScope(Key.EMAIL_BRANDED_SENDERS, "DEFAULT", ParameterReferenceType.ENVIRONMENT)).thenReturn(
            envOverride
        );

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getEmail().isBrandedSendersInherited()).isEqualTo(expectedInherited);
    }

    @Test
    void shouldNotMarkBrandedSendersInheritedForConsoleSettings() {
        // Organization scope has nothing above it to inherit branded senders from; the flag stays false.
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(new HashMap<>());

        ConsoleSettingsEntity consoleSettings = configService.getConsoleSettings(GraviteeContext.getExecutionContext());

        assertThat(consoleSettings.getEmail().isBrandedSendersInherited()).isFalse();
    }

    @Test
    void shouldResetPortalBrandedSendersByDeletingEnvParameterAndReturningInheritedSettings() {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());
        // After the delete there is no environment override and no valid system value in effect.
        lenient().when(mockParameterService.isSystemConfigured(Key.EMAIL_BRANDED_SENDERS)).thenReturn(false);
        when(mockParameterService.existsOnScope(Key.EMAIL_BRANDED_SENDERS, "DEFAULT", ParameterReferenceType.ENVIRONMENT)).thenReturn(
            false
        );

        PortalSettingsEntity portalSettings = configService.resetPortalBrandedSenders(GraviteeContext.getExecutionContext());

        verify(mockParameterService).delete(
            eq(GraviteeContext.getExecutionContext()),
            eq(Key.EMAIL_BRANDED_SENDERS),
            eq("DEFAULT"),
            eq(ParameterReferenceType.ENVIRONMENT)
        );
        // The refreshed settings resolve through delete -> getPortalSettings -> applyBrandedSendersInheritance to inherited.
        assertThat(portalSettings.getEmail().isBrandedSendersInherited()).isTrue();
    }

    @Test
    void shouldCreatePortalSettings() {
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_link_unlinked_portals_when_saving_environment_portal_settings() {
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortal().setUrl("https://portal.acme.io");

        configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

        var inOrder = inOrder(mockParameterService, defaultPortalDomainService);
        inOrder
            .verify(mockParameterService)
            .save(
                GraviteeContext.getExecutionContext(),
                PORTAL_URL,
                "https://portal.acme.io",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
        inOrder.verify(defaultPortalDomainService).ensureDefault("DEFAULT", "DEFAULT");
        inOrder.verify(defaultPortalDomainService).linkUnlinkedPortals("DEFAULT");
    }

    @Test
    @SneakyThrows
    void should_move_the_shared_portals_from_the_portal_url_read_before_saving() {
        var previousUrl = Optional.of(URI.create("http://localhost:4100/next").toURL());
        when(portalAddressDomainService.portalUrl("DEFAULT")).thenReturn(previousUrl);
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortal().setUrl("https://portal.acme.io");

        configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

        var inOrder = inOrder(portalAddressDomainService, mockParameterService, defaultPortalDomainService);
        inOrder.verify(portalAddressDomainService).portalUrl("DEFAULT");
        inOrder
            .verify(mockParameterService)
            .save(
                GraviteeContext.getExecutionContext(),
                PORTAL_URL,
                "https://portal.acme.io",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
        inOrder.verify(portalAddressDomainService).followPortalUrl("DEFAULT", previousUrl);
        inOrder.verify(defaultPortalDomainService).linkUnlinkedPortals("DEFAULT");
    }

    @Test
    void should_save_nothing_when_the_portal_url_is_a_host_a_portal_already_uses() {
        doThrow(new ValidationDomainException("Host [partners.acme.io] is already used by a portal"))
            .when(portalAddressDomainService)
            .validatePortalUrl("DEFAULT", "https://partners.acme.io");
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortal().setUrl("https://partners.acme.io");

        assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("partners.acme.io");

        verifyNoInteractions(mockParameterService, defaultPortalDomainService);
        verify(portalAddressDomainService, never()).followPortalUrl(any(), any());
    }

    @Test
    void should_resolve_the_saved_portal_url_rather_than_the_one_read_before_saving() {
        when(portalAddressDomainService.portalUrl("DEFAULT")).thenAnswer(invocation -> {
            GraviteeContext.getCurrentParameters().put(PORTAL_URL, "http://localhost:4100");
            return Optional.empty();
        });

        configService.save(GraviteeContext.getExecutionContext(), new PortalSettingsEntity());

        assertThat(GraviteeContext.getCurrentParameters()).doesNotContainKey(PORTAL_URL);
    }

    @Test
    void should_save_settings_and_link_unlinked_portals_when_the_environment_has_several_portals() {
        when(defaultPortalDomainService.ensureDefault("DEFAULT", "DEFAULT")).thenThrow(
            new SeveralPortalsInEnvironmentException("DEFAULT", List.of("[p1] \"One\"", "[p2] \"Two\""))
        );

        configService.save(GraviteeContext.getExecutionContext(), new PortalSettingsEntity());

        verify(defaultPortalDomainService).linkUnlinkedPortals("DEFAULT");
    }

    @Test
    void should_not_link_portals_when_saving_organization_settings() {
        configService.save(GraviteeContext.getExecutionContext(), new ConsoleSettingsEntity());

        verifyNoInteractions(defaultPortalDomainService);
    }

    @Test
    void shouldGetPortalSettingsWithPortalNextTogglesEnabled() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_ENABLED.key(), singletonList("true"));
        params.put(PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_TRANSFER_OWNERSHIP_ENABLED.key(), singletonList("true"));
        params.put(PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_INVITATIONS_ENABLED.key(), singletonList("true"));
        params.put(PORTAL_NEXT_SKIP_LOGIN_WITH_SINGLE_IDP_ENABLED.key(), singletonList("true"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(params);
        when(reCaptchaService.getSiteKey()).thenReturn("my-site-key");
        when(reCaptchaService.isEnabled()).thenReturn(false);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getEnabled())
            .as("portalNext applications.membership.enabled enabled")
            .isTrue();
        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getTransferOwnership().isEnabled())
            .as("portalNext applications.membership.transferOwnership enabled")
            .isTrue();
        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getInvitations().isEnabled())
            .as("portalNext applications.membership.invitations enabled")
            .isTrue();
        assertThat(portalSettings.getPortalNext().getSkipLoginWithSingleIdp().isEnabled())
            .as("portalNext skipLoginWithSingleIdp enabled")
            .isTrue();
    }

    @Test
    void shouldGetPortalSettingsWithPortalNextTogglesDefaultedToDisabled() {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());
        when(reCaptchaService.getSiteKey()).thenReturn("my-site-key");
        when(reCaptchaService.isEnabled()).thenReturn(false);

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getEnabled())
            .as("portalNext applications.membership.enabled disabled by default")
            .isFalse();
        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getTransferOwnership().isEnabled())
            .as("portalNext applications.membership.transferOwnership disabled by default")
            .isFalse();
        assertThat(portalSettings.getPortalNext().getApplications().getMembership().getInvitations().isEnabled())
            .as("portalNext applications.membership.invitations disabled by default")
            .isFalse();
        assertThat(portalSettings.getPortalNext().getSkipLoginWithSingleIdp().isEnabled())
            .as("portalNext skipLoginWithSingleIdp disabled by default")
            .isFalse();
    }

    @Test
    void shouldSavePortalNextToggles() {
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortalNext().getApplications().getMembership().setEnabled(true);
        portalSettingsEntity.getPortalNext().getApplications().getMembership().setTransferOwnership(new Enabled(false));
        portalSettingsEntity.getPortalNext().getApplications().getMembership().setInvitations(new Enabled(true));
        portalSettingsEntity.getPortalNext().setSkipLoginWithSingleIdp(new Enabled(true));

        configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_TRANSFER_OWNERSHIP_ENABLED,
            "false",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_INVITATIONS_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_SKIP_LOGIN_WITH_SINGLE_IDP_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_save_skip_login_with_single_idp_as_null_when_not_set() {
        configService.save(GraviteeContext.getExecutionContext(), new PortalSettingsEntity());

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_SKIP_LOGIN_WITH_SINGLE_IDP_ENABLED,
            (String) null,
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_define_default_application_creation_as_an_environment_setting_on_by_default() {
        assertThat(APPLICATION_DEFAULT_APPLICATION_ENABLED.key()).isEqualTo("application.defaultApplication.enabled");
        assertThat(APPLICATION_DEFAULT_APPLICATION_ENABLED.defaultValue()).isEqualTo("true");
        assertThat(APPLICATION_DEFAULT_APPLICATION_ENABLED.scopes()).containsExactly(KeyScope.ENVIRONMENT);
        assertThat(APPLICATION_DEFAULT_APPLICATION_ENABLED.isOverridable()).isFalse();
    }

    @Test
    void should_read_default_application_creation_as_on_when_never_stored() {
        givenStoredEnvironmentSettings(new HashMap<>());

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getApplication().getDefaultApplication().isEnabled()).isTrue();
    }

    @Test
    void should_read_the_environment_default_application_setting() {
        givenStoredEnvironmentSettings(Map.of(APPLICATION_DEFAULT_APPLICATION_ENABLED.key(), List.of("false")));

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getApplication().getDefaultApplication().isEnabled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void should_save_the_default_application_setting_when_sent(boolean enabled) {
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getApplication().setDefaultApplication(new Enabled(enabled));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            APPLICATION_DEFAULT_APPLICATION_ENABLED,
            Boolean.toString(enabled),
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_keep_the_stored_value_when_a_save_leaves_the_setting_out() {
        configService.save(GraviteeContext.getExecutionContext(), new PortalSettingsEntity());

        verifyDefaultApplicationSettingNotSaved();
    }

    @Test
    void should_report_the_setting_off_and_read_only_while_the_installation_locks_it() {
        lockDefaultApplicationCreation();
        givenStoredEnvironmentSettings(Map.of(APPLICATION_DEFAULT_APPLICATION_ENABLED.key(), List.of("true")));

        PortalSettingsEntity settings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(settings.getApplication().getDefaultApplication().isEnabled()).isFalse();
        assertThat(settings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY)).contains(
            APPLICATION_DEFAULT_APPLICATION_ENABLED.key()
        );
    }

    @Test
    void should_leave_the_setting_editable_when_the_installation_value_is_on() {
        givenStoredEnvironmentSettings(Map.of(APPLICATION_DEFAULT_APPLICATION_ENABLED.key(), List.of("false")));

        PortalSettingsEntity settings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(settings.getApplication().getDefaultApplication().isEnabled()).isFalse();
        assertThat(settings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY)).isNullOrEmpty();
    }

    @Test
    void should_store_nothing_when_turning_the_setting_on_while_locked() {
        lockDefaultApplicationCreation();
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getApplication().setDefaultApplication(new Enabled(true));
        settings.getApplication().getTypes().setSimpleType(new Enabled(false));

        assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings))
            .isInstanceOf(DefaultApplicationCreationLockedException.class)
            .hasMessage("Default application creation is disabled for this installation, so it cannot be turned on for this environment.");
        verifyNoInteractions(mockParameterService, portalAddressDomainService, defaultPortalDomainService);
    }

    @Test
    void should_save_other_settings_and_keep_the_stored_value_when_saving_off_while_locked() {
        lockDefaultApplicationCreation();
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getApplication().setDefaultApplication(new Enabled(false));
        settings.getApplication().getTypes().setSimpleType(new Enabled(false));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyDefaultApplicationSettingNotSaved();
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            APPLICATION_TYPE_SIMPLE_ENABLED,
            "false",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_save_other_settings_while_locked_when_the_setting_is_left_out() {
        lockDefaultApplicationCreation();
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getApplication().getTypes().setSimpleType(new Enabled(false));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyDefaultApplicationSettingNotSaved();
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            APPLICATION_TYPE_SIMPLE_ENABLED,
            "false",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    private void lockDefaultApplicationCreation() {
        when(defaultApplicationCreationPolicy.isLockedByInstallation()).thenReturn(true);
    }

    private void verifyDefaultApplicationSettingNotSaved() {
        verify(mockParameterService, never()).save(
            any(),
            eq(APPLICATION_DEFAULT_APPLICATION_ENABLED),
            nullable(String.class),
            any(),
            any()
        );
    }

    private void givenStoredEnvironmentSettings(Map<String, List<String>> storedValues) {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(storedValues);
    }

    @Test
    void should_default_csr_upload_and_certificate_download_to_false() {
        assertThat(PORTAL_NEXT_CSR_UPLOAD_ENABLED.defaultValue()).isEqualTo("false");
        assertThat(PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED.defaultValue()).isEqualTo("false");
    }

    @Test
    void should_read_csr_upload_and_certificate_download_as_off_when_never_stored() {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(new HashMap<>());

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getPortalNext().getCsrUpload().isEnabled()).isFalse();
        assertThat(portalSettings.getPortalNext().getCertificateDownload().isEnabled()).isFalse();
    }

    @Test
    void should_read_csr_upload_independently_of_certificate_download() {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(Map.of(PORTAL_NEXT_CSR_UPLOAD_ENABLED.key(), List.of("true")));

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getPortalNext().getCsrUpload().isEnabled()).isTrue();
        assertThat(portalSettings.getPortalNext().getCertificateDownload().isEnabled()).isFalse();
    }

    @Test
    void should_read_certificate_download_independently_of_csr_upload() {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(Map.of(PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED.key(), List.of("true")));

        PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

        assertThat(portalSettings.getPortalNext().getCsrUpload().isEnabled()).isFalse();
        assertThat(portalSettings.getPortalNext().getCertificateDownload().isEnabled()).isTrue();
    }

    @Test
    void should_save_csr_upload_and_certificate_download() {
        PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
        portalSettingsEntity.getPortalNext().setCsrUpload(new Enabled(true));
        portalSettingsEntity.getPortalNext().setCertificateDownload(new Enabled(false));

        configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_CSR_UPLOAD_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED,
            "false",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldGetConsoleSettings() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(COMPANY_NAME.key(), singletonList("ACME"));
        params.put(Key.CONSOLE_SCHEDULER_NOTIFICATIONS.key(), singletonList("11"));
        params.put(Key.ALERT_ENABLED.key(), singletonList("true"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(params);
        when(reCaptchaService.getSiteKey()).thenReturn("my-site-key");
        when(reCaptchaService.isEnabled()).thenReturn(true);

        ConsoleSettingsEntity consoleSettings = configService.getConsoleSettings(GraviteeContext.getExecutionContext());

        assertThat(consoleSettings).isNotNull();
        assertThat(consoleSettings.getScheduler().getNotificationsInSeconds()).as("scheduler notifications").isEqualTo(Integer.valueOf(11));
        assertThat(consoleSettings.getReCaptcha().getSiteKey()).as("recaptcha siteKey").isEqualTo("my-site-key");
        assertThat(consoleSettings.getAlert().getEnabled()).as("alerting enabled").isEqualTo(Boolean.TRUE);
        assertThat(consoleSettings.getReCaptcha().getEnabled()).as("recaptcha enabled").isEqualTo(Boolean.TRUE);
        assertThat(consoleSettings.getCors().getExposedHeaders().size()).as("cors exposed headers").isEqualTo(2);
        assertThat(consoleSettings.getAnalyticsPendo().getEnabled()).as("analytics pendo enabled").isEqualTo(Boolean.FALSE);
        assertThat(consoleSettings.getAnalyticsPendo().getApiKey()).as("analytics pendo apiKey").isEqualTo("");
        assertThat(consoleSettings.getLicenseExpirationNotification().getEnabled())
            .as("license expiration notification enabled")
            .isEqualTo(Boolean.TRUE);
    }

    @Test
    void shouldGetConsoleConfig() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(COMPANY_NAME.key(), singletonList("ACME"));
        params.put(Key.CONSOLE_SCHEDULER_NOTIFICATIONS.key(), singletonList("11"));
        params.put(Key.ALERT_ENABLED.key(), singletonList("true"));
        params.put(USER_GROUP_REQUIRED_ENABLED.key(), singletonList("true"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(params);
        when(reCaptchaService.getSiteKey()).thenReturn("my-site-key");
        when(reCaptchaService.isEnabled()).thenReturn(true);

        ConsoleConfigEntity consoleConfig = configService.getConsoleConfig(GraviteeContext.getExecutionContext());

        assertThat(consoleConfig).isNotNull();
        assertThat(consoleConfig.getScheduler().getNotificationsInSeconds()).as("scheduler notifications").isEqualTo(Integer.valueOf(11));
        assertThat(consoleConfig.getReCaptcha().getSiteKey()).as("recaptcha siteKey").isEqualTo("my-site-key");
        assertThat(consoleConfig.getUserGroup().getRequired().isEnabled()).as("user group required enabled").isTrue();
        assertThat(consoleConfig.getAlert().getEnabled()).as("alerting enabled").isEqualTo(Boolean.TRUE);
        assertThat(consoleConfig.getReCaptcha().getEnabled()).as("recaptcha enabled").isEqualTo(Boolean.TRUE);
        assertThat(consoleConfig.getLicenseExpirationNotification().getEnabled())
            .as("license expiration notification enabled")
            .isEqualTo(Boolean.TRUE);
    }

    @Test
    void shouldGetPortalConfig() {
        Map<String, List<String>> params = new HashMap<>();
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(params);
        when(accessPointQueryService.getKafkaGatewayAccessPoints(eq(GraviteeContext.getExecutionContext().getEnvironmentId()))).thenReturn(
            List.of(AccessPoint.builder().host("kafka.local").build())
        );

        PortalConfigEntity portalConfig = configService.getPortalConfig(GraviteeContext.getExecutionContext());

        assertThat(portalConfig).isNotNull();
        assertThat(portalConfig.getAccessPoints().getKafkaDomains()).containsExactly("kafka.local");
    }

    @Test
    void shouldGetConsoleSettingsFromEnvVar() {
        Map<String, List<String>> params = new HashMap<>();
        params.put(COMPANY_NAME.key(), singletonList("ACME"));
        params.put(Key.CONSOLE_AUTHENTICATION_LOCALLOGIN_ENABLED.key(), singletonList("false"));
        params.put(Key.CONSOLE_SCHEDULER_NOTIFICATIONS.key(), singletonList("11"));
        params.put(Key.ALERT_ENABLED.key(), singletonList("true"));
        params.put(Key.ANALYTICS_CLIENT_TIMEOUT.key(), singletonList("60000"));
        params.put(Key.CONSOLE_HTTP_CORS_EXPOSED_HEADERS.key(), singletonList("OnlyOneHeader"));

        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(params);

        lenient().when(mockParameterService.isSystemConfigured(Key.CONSOLE_AUTHENTICATION_LOCALLOGIN_ENABLED)).thenReturn(true);
        lenient().when(mockParameterService.isSystemConfigured(Key.CONSOLE_SCHEDULER_NOTIFICATIONS)).thenReturn(true);

        ConsoleSettingsEntity consoleSettings = configService.getConsoleSettings(GraviteeContext.getExecutionContext());

        assertThat(consoleSettings).isNotNull();
        assertThat(consoleSettings.getScheduler().getNotificationsInSeconds()).as("scheduler notifications").isEqualTo(Integer.valueOf(11));
        assertThat(consoleSettings.getCors().getExposedHeaders().size()).as("cors exposed headers").isEqualTo(1);
        List<String> readonlyMetadata = consoleSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY);
        assertThat(readonlyMetadata)
            .hasSize(3)
            .contains(
                CONSOLE_AUTHENTICATION_LOCALLOGIN_ENABLED.key(),
                CONSOLE_SCHEDULER_NOTIFICATIONS.key(),
                LIVE_SESSIONS_MAX_DURATION.key()
            );
    }

    @Test
    void shouldCreateConsoleSettings() {
        ConsoleSettingsEntity consoleSettingsEntity = new ConsoleSettingsEntity();
        consoleSettingsEntity.getAlert().setEnabled(true);
        consoleSettingsEntity.setLogging(
            Logging.builder()
                .maxDurationMillis(3000L)
                .audit(Logging.Audit.builder().enabled(true).trail(Logging.Audit.AuditTrail.builder().enabled(true).build()).build())
                .user(Logging.User.builder().displayed(true).build())
                .messageSampling(
                    MessageSampling.builder()
                        .count(MessageSampling.Count.builder().defaultValue(100).limit(10).build())
                        .probabilistic(MessageSampling.Probabilistic.builder().defaultValue(0.01).limit(0.5).build())
                        .temporal(MessageSampling.Temporal.builder().defaultValue("PT1S").limit("PT1S").build())
                        .build()
                )
                .build()
        );
        consoleSettingsEntity.setUserGroup(UserGroup.builder().required(new Enabled(true)).build());

        configService.save(GraviteeContext.getExecutionContext(), consoleSettingsEntity);

        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_DEFAULT_MAX_DURATION,
            "3000",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_USER_DISPLAYED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_AUDIT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_COUNT_DEFAULT,
            "100",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_COUNT_LIMIT,
            "10",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_TEMPORAL_DEFAULT,
            "PT1S",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_TEMPORAL_LIMIT,
            "PT1S",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_DEFAULT,
            "0.01",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_LIMIT,
            "0.5",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            LOGGING_AUDIT_TRAIL_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        verify(mockParameterService, times(1)).save(
            GraviteeContext.getExecutionContext(),
            USER_GROUP_REQUIRED_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldCreateConsoleSettingsForTrialInstance(boolean isTrialInstance) {
        ConsoleSettingsEntity consoleSettingsEntity = new ConsoleSettingsEntity();
        final Email emailSettings = new Email();
        emailSettings.setEnabled(true);
        emailSettings.setHost("test-host");
        emailSettings.setPort(5551);
        emailSettings.setFrom("noreply@example.com");
        emailSettings.setUsername("username");
        emailSettings.setPassword("password");
        emailSettings.setProtocol("protocol");
        emailSettings.setSubject("subject");
        final Email.EmailProperties emailProperties = new Email.EmailProperties();
        emailProperties.setAuth(true);
        emailProperties.setSslTrust("trust");
        emailProperties.setStartTlsEnable(true);
        emailSettings.setProperties(emailProperties);
        consoleSettingsEntity.setEmail(emailSettings);
        consoleSettingsEntity.getTrialInstance().setEnabled(isTrialInstance);

        configService.save(GraviteeContext.getExecutionContext(), consoleSettingsEntity);

        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_ENABLED),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_HOST),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PORT),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_FROM),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_USERNAME),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PASSWORD),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PROTOCOL),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_SUBJECT),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PROPERTIES_AUTH_ENABLED),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PROPERTIES_SSL_TRUST),
            any(String.class),
            any(),
            any()
        );
        verify(mockParameterService, isTrialInstance ? never() : times(1)).save(
            any(ExecutionContext.class),
            eq(EMAIL_PROPERTIES_STARTTLS_ENABLE),
            any(String.class),
            any(),
            any()
        );
    }

    @Test
    void shouldSaveWhenTheFromLockedBySystemConfigurationIsInvalid() {
        lenient().when(mockParameterService.isSystemConfigured(EMAIL_FROM)).thenReturn(true);
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("\"user@my.domain\"");
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldSaveWhenTheStoredFromIsInvalidAndLeftUnchanged() {
        stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList("Example, Inc <noreply@example.com>")));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("Example, Inc <noreply@example.com>");
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldRejectAnEditedInvalidFromWithoutSavingAnything() {
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("not-an-email");

        assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings))
            .isInstanceOf(ConstraintViolationException.class)
            .satisfies(e ->
                assertThat(((ConstraintViolationException) e).getConstraintViolations())
                    .extracting(ConstraintViolation::getMessage)
                    .containsExactly("must be a valid email address, optionally with a display name (e.g. \"Name <user@example.com>\")")
            );
        verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
    }

    @Test
    void shouldSaveAnEditedValidFrom() {
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("Example <noreply@example.com>");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            EMAIL_FROM,
            "Example <noreply@example.com>",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_not_store_the_inherited_from_that_an_environment_save_sends_back() {
        stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList(INHERITED_FROM)));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom(INHERITED_FROM);
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService, never()).save(any(ExecutionContext.class), eq(EMAIL_FROM), nullable(String.class), any(), any());
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_not_store_the_inherited_from_that_an_organization_save_sends_back() {
        stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList(INHERITED_FROM)), ParameterReferenceType.ORGANIZATION);
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom(INHERITED_FROM);
        settings.getAlert().setEnabled(true);

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService, never()).save(any(ExecutionContext.class), eq(EMAIL_FROM), nullable(String.class), any(), any());
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @Test
    void should_store_a_from_that_differs_from_the_inherited_one() {
        stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList(INHERITED_FROM)));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("noreply@environment.example");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            EMAIL_FROM,
            "noreply@environment.example",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_keep_saving_a_from_already_stored_at_this_level() {
        stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList("noreply@environment.example")));
        lenient().when(mockParameterService.existsOnScope(EMAIL_FROM, "DEFAULT", ParameterReferenceType.ENVIRONMENT)).thenReturn(true);
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("noreply@environment.example");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            EMAIL_FROM,
            "noreply@environment.example",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void should_keep_saving_a_from_already_stored_at_the_organization() {
        stubStoredSenderSettings(
            Map.of(EMAIL_FROM.key(), singletonList("noreply@organization.example")),
            ParameterReferenceType.ORGANIZATION
        );
        lenient().when(mockParameterService.existsOnScope(EMAIL_FROM, "DEFAULT", ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom("noreply@organization.example");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            EMAIL_FROM,
            "noreply@organization.example",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @Test
    void should_not_store_the_inherited_branded_senders_that_an_environment_save_sends_back() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@organization.example"))));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@organization.example")));
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyNotSaved(EMAIL_BRANDED_SENDERS);
        verifyPortalUrlSaved();
    }

    @Test
    void should_not_store_the_inherited_empty_branded_senders_that_an_environment_save_sends_back() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList("[]")));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of());
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyNotSaved(EMAIL_BRANDED_SENDERS);
        verifyPortalUrlSaved();
    }

    @Test
    void should_not_store_the_default_empty_branded_senders_that_an_organization_save_sends_back() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList("[]")), ParameterReferenceType.ORGANIZATION);
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of());
        settings.getAlert().setEnabled(true);

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyNotSaved(EMAIL_BRANDED_SENDERS);
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @ParameterizedTest
    @EnumSource(value = JsonInclude.Include.class, names = { "ALWAYS", "NON_NULL" })
    void should_not_store_an_inherited_branded_sender_without_subject_after_a_json_round_trip(JsonInclude.Include subjectInclusion)
        throws JsonProcessingException {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@organization.example"))));
        ObjectMapper client = new ObjectMapper()
            .setSerializationInclusion(subjectInclusion)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        String read = client.writeValueAsString(configService.getPortalSettings(GraviteeContext.getExecutionContext()));
        PortalSettingsEntity sentBack = client.readValue(read, PortalSettingsEntity.class);
        assertThat(sentBack.getEmail().getBrandedSenders()).containsExactly(brandedSender("noreply@organization.example"));

        configService.save(GraviteeContext.getExecutionContext(), sentBack);

        verifyNotSaved(EMAIL_BRANDED_SENDERS);
    }

    @Test
    void should_store_branded_senders_that_differ_from_the_inherited_ones() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@organization.example"))));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@environment.example")));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyBrandedSendersSaved(storedBrandedSenders("noreply@environment.example"), ParameterReferenceType.ENVIRONMENT);
    }

    @Test
    void should_store_an_empty_list_when_an_environment_removes_the_inherited_branded_senders() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@organization.example"))));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of());

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyBrandedSendersSaved("[]", ParameterReferenceType.ENVIRONMENT);
    }

    @Test
    void should_keep_saving_branded_senders_already_stored_at_this_level() {
        stubStoredSenderSettings(Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@environment.example"))));
        lenient()
            .when(mockParameterService.existsOnScope(EMAIL_BRANDED_SENDERS, "DEFAULT", ParameterReferenceType.ENVIRONMENT))
            .thenReturn(true);
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@environment.example")));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyBrandedSendersSaved(storedBrandedSenders("noreply@environment.example"), ParameterReferenceType.ENVIRONMENT);
    }

    @Test
    void should_keep_saving_branded_senders_already_stored_at_the_organization() {
        stubStoredSenderSettings(
            Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(storedBrandedSenders("noreply@organization.example"))),
            ParameterReferenceType.ORGANIZATION
        );
        lenient()
            .when(mockParameterService.existsOnScope(EMAIL_BRANDED_SENDERS, "DEFAULT", ParameterReferenceType.ORGANIZATION))
            .thenReturn(true);
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@organization.example")));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyBrandedSendersSaved(storedBrandedSenders("noreply@organization.example"), ParameterReferenceType.ORGANIZATION);
    }

    @Test
    void should_store_changed_branded_senders_without_storing_the_inherited_from() {
        stubInheritedFromAndBrandedSenders();
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom(INHERITED_FROM);
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@environment.example")));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyNotSaved(EMAIL_FROM);
        verifyBrandedSendersSaved(storedBrandedSenders("noreply@environment.example"), ParameterReferenceType.ENVIRONMENT);
    }

    @Test
    void should_store_a_changed_from_without_storing_the_inherited_branded_senders() {
        stubInheritedFromAndBrandedSenders();
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setFrom("noreply@environment.example");
        settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@organization.example")));

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verifyNotSaved(EMAIL_BRANDED_SENDERS);
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            EMAIL_FROM,
            "noreply@environment.example",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldSaveWhenTheBrandedSendersLockedBySystemConfigurationAreInvalid() {
        lenient().when(mockParameterService.isSystemConfigured(Key.EMAIL_BRANDED_SENDERS)).thenReturn(true);
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("Example, Inc <noreply@example.com>")));
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldSaveWhenAStoredBrandedSenderIsInvalidAndLeftUnchanged() {
        BrandedSenderConfig stored = brandedSender("Example, Inc <noreply@example.com>");
        stubStoredSenderSettings(Map.of(Key.EMAIL_BRANDED_SENDERS.key(), singletonList(BrandedSenders.write(List.of(stored)))));
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(stored, brandedSender("noreply@example.org")));
        settings.getPortal().setUrl("ACME");

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Test
    void shouldRejectANewInvalidBrandedSender() {
        PortalSettingsEntity settings = new PortalSettingsEntity();
        settings.getEmail().setBrandedSenders(List.of(brandedSender("Example, Inc <noreply@example.com>")));

        assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).isInstanceOf(
            ConstraintViolationException.class
        );
        verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
    }

    @Test
    void shouldRejectAnEditedInvalidFromInConsoleSettings() {
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom("not-an-email");

        assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).isInstanceOf(
            ConstraintViolationException.class
        );
    }

    @Test
    void shouldSaveConsoleSettingsWhenTheFromLockedBySystemConfigurationIsInvalid() {
        lenient().when(mockParameterService.isSystemConfigured(EMAIL_FROM)).thenReturn(true);
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom("\"user@my.domain\"");
        settings.getAlert().setEnabled(true);

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @Test
    void shouldSaveConsoleSettingsWhenStoredSenderSettingsAreInvalidAndLeftUnchanged() {
        BrandedSenderConfig storedBrandedSender = brandedSender("Legacy, Inc <noreply@example.com>");
        stubStoredSenderSettings(
            Map.of(
                EMAIL_FROM.key(),
                singletonList("Example, Inc <noreply@example.com>"),
                Key.EMAIL_BRANDED_SENDERS.key(),
                singletonList(BrandedSenders.write(List.of(storedBrandedSender)))
            ),
            ParameterReferenceType.ORGANIZATION
        );
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom("Example, Inc <noreply@example.com>");
        settings.getEmail().setBrandedSenders(List.of(storedBrandedSender));
        settings.getAlert().setEnabled(true);

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
    }

    @Test
    void shouldNotCheckSenderSettingsOfATrialInstanceSinceTheyAreNotSaved() {
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getEmail().setFrom("not-an-email");
        settings.getTrialInstance().setEnabled(true);

        configService.save(GraviteeContext.getExecutionContext(), settings);

        verify(mockParameterService, never()).save(any(ExecutionContext.class), eq(EMAIL_FROM), anyString(), any(), any());
    }

    @Test
    void should_give_the_default_longest_live_session_when_the_installation_sets_none() {
        // Given
        stubLiveSessionsMaxDuration(LIVE_SESSIONS_MAX_DURATION.defaultValue());

        // When
        ConsoleConfigEntity consoleConfig = configService.getConsoleConfig(GraviteeContext.getExecutionContext());

        // Then
        assertThat(consoleConfig.getLiveSessions().getMaxDuration()).isEqualTo(3_600_000L);
    }

    @ParameterizedTest
    @CsvSource({ "1800000", "28800000", "1", "' 1800000 '" })
    void should_give_the_longest_live_session_set_by_the_installation_without_any_log(String value) {
        // Given
        stubLiveSessionsMaxDuration(value);
        List<Long> maxDurations = new ArrayList<>();

        // When
        List<ILoggingEvent> logs = logsOf(() -> {
            maxDurations.add(configService.getConsoleConfig(GraviteeContext.getExecutionContext()).getLiveSessions().getMaxDuration());
            maxDurations.add(configService.getConsoleSettings(GraviteeContext.getExecutionContext()).getLiveSessions().getMaxDuration());
        });

        // Then
        assertThat(maxDurations).containsExactly(Long.parseLong(value.trim()), Long.parseLong(value.trim()));
        assertThat(logs).isEmpty();
    }

    static Stream<Arguments> liveSessionsMaxDurationsThatCannotBeUsed() {
        return Stream.of(
            Arguments.of("no value", null),
            Arguments.of("an empty value", ""),
            Arguments.of("a blank value", "   "),
            Arguments.of("a text", "toto"),
            Arguments.of("an ISO 8601 duration", "PT1H"),
            Arguments.of("a scientific notation", "3.6e+06"),
            Arguments.of("zero", "0"),
            Arguments.of("a negative number", "-1"),
            Arguments.of("more than the largest long", "9223372036854775808")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("liveSessionsMaxDurationsThatCannotBeUsed")
    void should_give_the_default_longest_live_session_and_warn_only_once_about_a_value_it_cannot_use(String caseName, String value) {
        // Given
        stubLiveSessionsMaxDuration(value);
        List<Long> maxDurations = new ArrayList<>();

        // When
        List<ILoggingEvent> logs = logsOf(() -> {
            maxDurations.add(configService.getConsoleSettings(GraviteeContext.getExecutionContext()).getLiveSessions().getMaxDuration());
            maxDurations.add(configService.getConsoleSettings(GraviteeContext.getExecutionContext()).getLiveSessions().getMaxDuration());
        });

        // Then
        assertThat(maxDurations).containsExactly(3_600_000L, 3_600_000L);
        assertThat(logs)
            .filteredOn(log -> log.getLevel() == Level.WARN)
            .singleElement()
            .satisfies(log ->
                assertThat(log.getFormattedMessage()).contains(LIVE_SESSIONS_MAX_DURATION.key(), "[" + value + "]", "3600000")
            );
    }

    @Test
    void should_always_mark_the_longest_live_session_readonly() {
        // Given
        stubLiveSessionsMaxDuration(LIVE_SESSIONS_MAX_DURATION.defaultValue());

        // When
        ConsoleSettingsEntity consoleSettings = configService.getConsoleSettings(GraviteeContext.getExecutionContext());

        // Then
        assertThat(consoleSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY)).containsExactly(
            LIVE_SESSIONS_MAX_DURATION.key()
        );
    }

    @Test
    void should_never_save_the_longest_live_session() {
        // Given
        ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
        settings.getLiveSessions().setMaxDuration(42L);
        settings.getAlert().setEnabled(true);

        // When
        configService.save(GraviteeContext.getExecutionContext(), settings);

        // Then
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            ALERT_ENABLED,
            "true",
            "DEFAULT",
            ParameterReferenceType.ORGANIZATION
        );
        assertThat(mockingDetails(mockParameterService).getInvocations())
            .filteredOn(invocation -> invocation.getMethod().getName().equals("save"))
            .noneMatch(invocation -> Arrays.asList(invocation.getArguments()).contains(LIVE_SESSIONS_MAX_DURATION));
    }

    private static List<ILoggingEvent> logsOf(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(ConfigServiceImpl.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            action.run();
        } finally {
            logger.detachAppender(logs);
        }
        return logs.list;
    }

    private void stubLiveSessionsMaxDuration(String value) {
        when(
            mockParameterService.find(GraviteeContext.getExecutionContext(), LIVE_SESSIONS_MAX_DURATION, ParameterReferenceType.SYSTEM)
        ).thenReturn(value);
    }

    @Nested
    @DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
    class PreviousApiKeyExpiry {

        @Test
        void should_default_the_parameter_to_two_hours() {
            assertThat(PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY.defaultValue()).isEqualTo("PT2H");
        }

        @Test
        void should_read_two_hours_when_never_stored() {
            stubStoredParameters(new HashMap<>());

            PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

            assertThat(previousKeyExpiry(portalSettings)).isEqualTo("PT2H");
        }

        @Test
        void should_read_the_stored_value_unchanged() {
            stubStoredParameters(Map.of(PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY.key(), List.of("P14D")));

            PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

            assertThat(previousKeyExpiry(portalSettings)).isEqualTo("P14D");
        }

        @Test
        void should_save_the_value() {
            PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
            portalSettingsEntity.getPlan().getSecurity().getApiKeyRenewal().setPreviousKeyExpiry("P14D");

            configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

            verify(mockParameterService).save(
                GraviteeContext.getExecutionContext(),
                PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY,
                "P14D",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
        }

        @Test
        void should_save_the_value_alongside_the_other_plan_security_settings() {
            PortalSettingsEntity portalSettingsEntity = new PortalSettingsEntity();
            portalSettingsEntity.getPlan().getSecurity().setApikey(new Enabled(true));
            portalSettingsEntity.getPlan().getSecurity().getApiKeyRenewal().setPreviousKeyExpiry("P14D");

            configService.save(GraviteeContext.getExecutionContext(), portalSettingsEntity);

            verify(mockParameterService).save(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_ENABLED,
                "true",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
            verify(mockParameterService).save(
                GraviteeContext.getExecutionContext(),
                PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY,
                "P14D",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
        }

        @Test
        void should_mark_the_value_readonly_when_set_by_the_installation_configuration() {
            stubStoredParameters(new HashMap<>());
            lenient().when(mockParameterService.isSystemConfigured(PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY)).thenReturn(true);

            PortalSettingsEntity portalSettings = configService.getPortalSettings(GraviteeContext.getExecutionContext());

            assertThat(portalSettings.getMetadata().get(PortalSettingsEntity.METADATA_READONLY)).contains(
                PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY.key()
            );
        }

        private String previousKeyExpiry(PortalSettingsEntity settings) {
            return settings.getPlan().getSecurity().getApiKeyRenewal().getPreviousKeyExpiry();
        }

        private void stubStoredParameters(Map<String, List<String>> storedValues) {
            when(
                mockParameterService.findAll(
                    eq(GraviteeContext.getExecutionContext()),
                    any(List.class),
                    any(Function.class),
                    eq("DEFAULT"),
                    eq(ParameterReferenceType.ENVIRONMENT)
                )
            ).thenReturn(storedValues);
        }
    }

    @Nested
    @DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
    class BrandedSenderLicense {

        @BeforeEach
        void lock_the_organization() {
            lenient().when(brandedSenderPolicy.isLocked("DEFAULT")).thenReturn(true);
        }

        @Test
        void should_refuse_a_new_from_in_environment_settings() {
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");

            assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings))
                .isInstanceOf(ForbiddenFeatureException.class)
                .hasMessage("Feature 'apim-branded-sender' is not available with your license tier");
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_a_new_from_in_an_environment_of_a_locked_organization() {
            lenient().when(brandedSenderPolicy.isLocked("org-1")).thenReturn(true);
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");

            assertThatThrownBy(() -> configService.save(new ExecutionContext("org-1", "env-1"), settings)).isInstanceOf(
                ForbiddenFeatureException.class
            );
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_a_new_branded_sender_in_an_environment_of_a_locked_organization() {
            lenient().when(brandedSenderPolicy.isLocked("org-1")).thenReturn(true);
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@example.com")));

            assertThatThrownBy(() -> configService.save(new ExecutionContext("org-1", "env-1"), settings)).isInstanceOf(
                ForbiddenFeatureException.class
            );
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_a_new_from_in_organization_settings() {
            ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");

            assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).isInstanceOf(
                ForbiddenFeatureException.class
            );
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_a_new_branded_sender() {
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@example.com")));

            assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings))
                .isInstanceOf(ForbiddenFeatureException.class)
                .hasMessage("Feature 'apim-branded-sender' is not available with your license tier");
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_a_new_branded_sender_in_organization_settings() {
            ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@example.com")));

            assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).isInstanceOf(
                ForbiddenFeatureException.class
            );
            verify(mockParameterService, never()).save(any(ExecutionContext.class), any(Key.class), anyString(), any(), any());
        }

        @Test
        void should_refuse_an_edited_branded_sender() {
            stubStoredSenderSettings(
                Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(BrandedSenders.write(List.of(brandedSender("noreply@example.com")))))
            );
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of(brandedSender("other@example.com")));

            assertThatThrownBy(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).isInstanceOf(
                ForbiddenFeatureException.class
            );
        }

        @Test
        void should_save_when_a_stored_branded_sender_is_removed() {
            stubStoredSenderSettings(
                Map.of(EMAIL_BRANDED_SENDERS.key(), singletonList(BrandedSenders.write(List.of(brandedSender("noreply@example.com")))))
            );
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of());
            settings.getPortal().setUrl("ACME");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verifyPortalUrlSaved();
        }

        @Test
        void should_ignore_a_from_set_in_the_installation_configuration() {
            lenient().when(mockParameterService.isSystemConfigured(EMAIL_FROM)).thenReturn(true);
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");
            settings.getPortal().setUrl("ACME");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verifyPortalUrlSaved();
        }

        @Test
        void should_ignore_branded_senders_set_in_the_installation_configuration() {
            lenient().when(mockParameterService.isSystemConfigured(EMAIL_BRANDED_SENDERS)).thenReturn(true);
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@example.com")));
            settings.getPortal().setUrl("ACME");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verifyPortalUrlSaved();
        }

        @Test
        void should_ignore_the_senders_of_a_trial_instance() {
            ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");
            settings.getEmail().setBrandedSenders(List.of(brandedSender("noreply@example.com")));
            settings.getTrialInstance().setEnabled(true);

            assertThatCode(() -> configService.save(GraviteeContext.getExecutionContext(), settings)).doesNotThrowAnyException();
        }

        @Test
        void should_save_other_settings_when_the_stored_sender_is_left_unchanged() {
            BrandedSenderConfig storedBrandedSender = brandedSender("noreply@example.com");
            stubStoredSenderSettings(
                Map.of(
                    EMAIL_FROM.key(),
                    singletonList("Example <noreply@example.com>"),
                    EMAIL_BRANDED_SENDERS.key(),
                    singletonList(BrandedSenders.write(List.of(storedBrandedSender)))
                )
            );
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");
            settings.getEmail().setBrandedSenders(List.of(storedBrandedSender));
            settings.getPortal().setUrl("ACME");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verifyPortalUrlSaved();
        }

        @Test
        void should_save_other_organization_settings_when_the_stored_sender_is_left_unchanged() {
            BrandedSenderConfig storedBrandedSender = brandedSender("noreply@example.com");
            stubStoredSenderSettings(
                Map.of(
                    EMAIL_FROM.key(),
                    singletonList("Example <noreply@example.com>"),
                    EMAIL_BRANDED_SENDERS.key(),
                    singletonList(BrandedSenders.write(List.of(storedBrandedSender)))
                ),
                ParameterReferenceType.ORGANIZATION
            );
            ConsoleSettingsEntity settings = new ConsoleSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");
            settings.getEmail().setBrandedSenders(List.of(storedBrandedSender));
            settings.getAlert().setEnabled(true);

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verify(mockParameterService).save(
                GraviteeContext.getExecutionContext(),
                ALERT_ENABLED,
                "true",
                "DEFAULT",
                ParameterReferenceType.ORGANIZATION
            );
        }

        @Test
        void should_save_when_the_from_is_cleared_back_to_the_default() {
            stubStoredSenderSettings(Map.of(EMAIL_FROM.key(), singletonList("Example <noreply@example.com>")));
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom(null);
            settings.getPortal().setUrl("ACME");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verifyPortalUrlSaved();
        }

        @Test
        void should_save_a_new_from_when_the_organization_is_not_locked() {
            when(brandedSenderPolicy.isLocked("DEFAULT")).thenReturn(false);
            PortalSettingsEntity settings = new PortalSettingsEntity();
            settings.getEmail().setFrom("Example <noreply@example.com>");

            configService.save(GraviteeContext.getExecutionContext(), settings);

            verify(mockParameterService).save(
                GraviteeContext.getExecutionContext(),
                EMAIL_FROM,
                "Example <noreply@example.com>",
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            );
        }
    }

    private void verifyPortalUrlSaved() {
        verify(mockParameterService).save(
            GraviteeContext.getExecutionContext(),
            PORTAL_URL,
            "ACME",
            "DEFAULT",
            ParameterReferenceType.ENVIRONMENT
        );
    }

    private void verifyNotSaved(Key key) {
        verify(mockParameterService, never()).save(any(ExecutionContext.class), eq(key), nullable(String.class), any(), any());
    }

    private void verifyBrandedSendersSaved(String value, ParameterReferenceType referenceType) {
        verify(mockParameterService).save(GraviteeContext.getExecutionContext(), EMAIL_BRANDED_SENDERS, value, "DEFAULT", referenceType);
    }

    private void stubInheritedFromAndBrandedSenders() {
        stubStoredSenderSettings(
            Map.of(
                EMAIL_FROM.key(),
                singletonList(INHERITED_FROM),
                EMAIL_BRANDED_SENDERS.key(),
                singletonList(storedBrandedSenders("noreply@organization.example"))
            )
        );
    }

    private static String storedBrandedSenders(String from) {
        return BrandedSenders.write(List.of(brandedSender(from)));
    }

    private void stubStoredSenderSettings(Map<String, List<String>> storedValues) {
        stubStoredSenderSettings(storedValues, ParameterReferenceType.ENVIRONMENT);
    }

    private void stubStoredSenderSettings(Map<String, List<String>> storedValues, ParameterReferenceType referenceType) {
        when(
            mockParameterService.findAll(
                eq(GraviteeContext.getExecutionContext()),
                any(List.class),
                any(Function.class),
                eq("DEFAULT"),
                eq(referenceType)
            )
        ).thenReturn(storedValues);
    }

    private static BrandedSenderConfig brandedSender(String from) {
        return BrandedSenderConfig.builder().domains(List.of("example.com")).from(from).build();
    }
}
