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

import static io.gravitee.rest.api.model.parameters.Key.LIVE_SESSIONS_MAX_DURATION;
import static io.gravitee.rest.api.service.impl.ParameterServiceImpl.KV_SEPARATOR;
import static io.gravitee.rest.api.service.impl.ParameterServiceImpl.SEPARATOR;
import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static java.util.stream.Collectors.toMap;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.exception.SeveralPortalsInEnvironmentException;
import io.gravitee.rest.api.model.annotations.ParameterKey;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.settings.AbstractCommonSettingsEntity;
import io.gravitee.rest.api.model.settings.AccessPoints;
import io.gravitee.rest.api.model.settings.CommonAuthentication;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.ConsoleReCaptcha;
import io.gravitee.rest.api.model.settings.ConsoleSettingsEntity;
import io.gravitee.rest.api.model.settings.Email;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.LiveSessions;
import io.gravitee.rest.api.model.settings.Newsletter;
import io.gravitee.rest.api.model.settings.PortalAuthentication;
import io.gravitee.rest.api.model.settings.PortalConfigEntity;
import io.gravitee.rest.api.model.settings.PortalReCaptcha;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.NewsletterService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.ReCaptchaService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.DefaultApplicationCreationLockedException;
import io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException;
import io.gravitee.rest.api.service.validator.SenderSettingsValidator;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.stereotype.Component;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class ConfigServiceImpl extends AbstractService implements ConfigService {

    private static final ObjectMapper MAPPER = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Autowired
    private ParameterService parameterService;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private SenderSettingsValidator senderSettingsValidator;

    @Autowired
    private NewsletterService newsletterService;

    @Autowired
    private ReCaptchaService reCaptchaService;

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    private AccessPointQueryService accessPointQueryService;

    @Autowired
    private DefaultApplicationCreationPolicy defaultApplicationCreationPolicy;

    @Autowired
    private BrandedSenderPolicy brandedSenderPolicy;

    @Lazy
    @Autowired
    private DefaultPortalDomainService defaultPortalDomainService;

    @Lazy
    @Autowired
    private PortalAddressDomainService portalAddressDomainService;

    private static final String SENSITIVE_VALUE = "********";

    // Every portal page load reads the console settings: an unusable value is reported once per start, not per read.
    private final AtomicBoolean unusableLiveSessionsMaxDurationReported = new AtomicBoolean();

    @Override
    public boolean portalLoginForced(ExecutionContext executionContext) {
        boolean result = false;
        final PortalAuthentication auth = getPortalSettings(executionContext).getAuthentication();
        if (auth.getForceLogin() != null) {
            result = auth.getForceLogin().isEnabled();
        }
        return result;
    }

    @Override
    public PortalConfigEntity getPortalConfig(ExecutionContext executionContext) {
        PortalConfigEntity portalConfigEntity = MAPPER.convertValue(getPortalSettings(executionContext), PortalConfigEntity.class);

        AccessPoints accessPoints = new AccessPoints();
        accessPoints.setKafkaDomains(
            accessPointQueryService
                .getKafkaGatewayAccessPoints(executionContext.getEnvironmentId())
                .stream()
                .map(AccessPoint::getHost)
                .toList()
        );
        portalConfigEntity.setAccessPoints(accessPoints);

        return portalConfigEntity;
    }

    @Override
    public PortalSettingsEntity getPortalSettings(ExecutionContext executionContext) {
        PortalSettingsEntity portalConfigEntity = new PortalSettingsEntity();
        Object[] objects = getObjectArray(portalConfigEntity);

        loadConfigByReference(
            executionContext,
            objects,
            portalConfigEntity,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
        enhanceFromConfigFile(portalConfigEntity);
        enhanceUrlFromService(executionContext, portalConfigEntity);
        applyInstallationLocks(portalConfigEntity);

        return portalConfigEntity;
    }

    @Override
    public PortalSettingsEntity resetPortalBrandedSenders(ExecutionContext executionContext) {
        parameterService.delete(
            executionContext,
            Key.EMAIL_BRANDED_SENDERS,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
        return getPortalSettings(executionContext);
    }

    @Override
    public ConsoleConfigEntity getConsoleConfig(ExecutionContext executionContext) {
        return MAPPER.convertValue(getConsoleSettings(executionContext), ConsoleConfigEntity.class);
    }

    @Override
    public ConsoleSettingsEntity getConsoleSettings(ExecutionContext executionContext) {
        ConsoleSettingsEntity consoleConfigEntity = new ConsoleSettingsEntity();
        Object[] objects = getObjectArray(consoleConfigEntity);

        loadConfigByReference(
            executionContext,
            objects,
            consoleConfigEntity,
            executionContext.getOrganizationId(),
            ParameterReferenceType.ORGANIZATION
        );
        loadLiveSessions(executionContext, consoleConfigEntity);
        enhanceFromConfigFile(consoleConfigEntity);

        enhanceUrlFromService(executionContext, consoleConfigEntity);
        hideForTrialInstance(consoleConfigEntity);

        return consoleConfigEntity;
    }

    /**
     * Outside the generic loading: the save must never write it, and a value that cannot be used must not fail the read.
     */
    private void loadLiveSessions(ExecutionContext executionContext, ConsoleSettingsEntity consoleSettings) {
        consoleSettings.getLiveSessions().setMaxDuration(liveSessionsMaxDuration(executionContext));
        consoleSettings.getMetadata().add(ConsoleSettingsEntity.METADATA_READONLY, LIVE_SESSIONS_MAX_DURATION.key());
    }

    private long liveSessionsMaxDuration(ExecutionContext executionContext) {
        var value = parameterService.find(executionContext, LIVE_SESSIONS_MAX_DURATION, ParameterReferenceType.SYSTEM);
        return LiveSessions.usableMaxDuration(value).orElseGet(() -> {
            if (unusableLiveSessionsMaxDurationReported.compareAndSet(false, true)) {
                log.warn(
                    "Ignoring the value [{}] of [{}], which is not a positive number of milliseconds. Using the default, {}.",
                    value,
                    LIVE_SESSIONS_MAX_DURATION.key(),
                    LIVE_SESSIONS_MAX_DURATION.defaultValue()
                );
            }
            return LiveSessions.DEFAULT_MAX_DURATION;
        });
    }

    /**
     * Flags whether the Environment inherits the Organization branded-senders value — true only at ENVIRONMENT scope
     * when no environment-level override exists and no valid system value is in effect. No-op for other keys/scopes
     * (the Organization response has nothing above it to inherit from).
     */
    private void applyBrandedSendersInheritance(
        Object object,
        Key parameterKey,
        ParameterReferenceType referenceType,
        String referenceId,
        boolean systemConfigured
    ) {
        if (
            parameterKey == Key.EMAIL_BRANDED_SENDERS &&
            referenceType == ParameterReferenceType.ENVIRONMENT &&
            object instanceof Email email
        ) {
            boolean environmentOverride = parameterService.existsOnScope(
                Key.EMAIL_BRANDED_SENDERS,
                referenceId,
                ParameterReferenceType.ENVIRONMENT
            );
            email.setBrandedSendersInherited(!systemConfigured && !environmentOverride);
        }
    }

    private void loadConfigByReference(
        ExecutionContext executionContext,
        Object[] objects,
        AbstractCommonSettingsEntity configEntity,
        String referenceId,
        ParameterReferenceType referenceType
    ) {
        // get values from DB
        final List<Key> parameterKeys = new ArrayList<>();
        for (Object o : objects) {
            for (Field f : o.getClass().getDeclaredFields()) {
                ParameterKey parameterKey = f.getAnnotation(ParameterKey.class);
                if (parameterKey != null) {
                    parameterKeys.add(parameterKey.value());
                }
            }
        }
        Map<String, List<String>> parameterMap = parameterService.findAll(
            executionContext,
            parameterKeys,
            value -> value == null ? null : value.trim(),
            referenceId,
            referenceType
        );

        // set values
        for (Object o : objects) {
            for (Field f : o.getClass().getDeclaredFields()) {
                ParameterKey parameterKey = f.getAnnotation(ParameterKey.class);
                if (parameterKey != null) {
                    boolean accessible = f.isAccessible();
                    f.setAccessible(true);
                    try {
                        List<String> values = parameterMap.get(parameterKey.value().key());
                        boolean systemConfigured = parameterService.isSystemConfigured(parameterKey.value());
                        if (systemConfigured) {
                            configEntity.getMetadata().add(PortalSettingsEntity.METADATA_READONLY, parameterKey.value().key());
                        }
                        applyBrandedSendersInheritance(o, parameterKey.value(), referenceType, referenceId, systemConfigured);
                        final String defaultValue = parameterKey.value().defaultValue();
                        if (Enabled.class.isAssignableFrom(f.getType())) {
                            f.set(
                                o,
                                Boolean.parseBoolean(getFirstValueOrDefault(values, defaultValue)) ? new Enabled(true) : new Enabled(false)
                            );
                        } else if (Boolean.class.isAssignableFrom(f.getType())) {
                            f.set(o, Boolean.valueOf(getFirstValueOrDefault(values, defaultValue)));
                        } else if (Integer.class.isAssignableFrom(f.getType())) {
                            f.set(o, Integer.valueOf(getFirstValueOrDefault(values, defaultValue)));
                        } else if (Double.class.isAssignableFrom(f.getType())) {
                            f.set(o, Double.valueOf(getFirstValueOrDefault(values, defaultValue)));
                        } else if (Long.class.isAssignableFrom(f.getType())) {
                            f.set(o, Long.valueOf(getFirstValueOrDefault(values, defaultValue)));
                        } else if (List.class.isAssignableFrom(f.getType())) {
                            if (values == null || values.isEmpty()) {
                                if (StringUtils.isNotEmpty(defaultValue)) {
                                    f.set(o, Arrays.asList(defaultValue.split(SEPARATOR)));
                                } else {
                                    f.set(o, emptyList());
                                }
                            } else {
                                f.set(o, values);
                            }
                        } else if (Map.class.isAssignableFrom(f.getType())) {
                            if (values == null || values.isEmpty()) {
                                if (defaultValue == null) {
                                    f.set(o, emptyMap());
                                } else {
                                    f.set(o, singletonMap(defaultValue.split(KV_SEPARATOR)[0], defaultValue.split(KV_SEPARATOR)[1]));
                                }
                            } else {
                                f.set(
                                    o,
                                    values
                                        .stream()
                                        .collect(
                                            toMap(
                                                v -> v.split(KV_SEPARATOR)[0],
                                                v -> {
                                                    final String[] split = v.split(KV_SEPARATOR);
                                                    if (split.length < 2) {
                                                        return "";
                                                    }
                                                    return split[1];
                                                }
                                            )
                                        )
                                );
                            }
                        } else {
                            // If the parameter contains a sensitive info, we return dummy value
                            if (!parameterKey.sensitive()) {
                                f.set(o, getFirstValueOrDefault(values, defaultValue));
                            } else {
                                f.set(o, SENSITIVE_VALUE);
                            }
                        }
                    } catch (IllegalAccessException e) {
                        log.error("Unable to set parameter {}. Use the default value", parameterKey.value().key(), e);
                    }
                    f.setAccessible(accessible);
                }
            }
        }
    }

    private String getFirstValueOrDefault(final List<String> values, final String defaultValue) {
        if (values == null || values.isEmpty()) {
            return defaultValue;
        }
        return values.get(0);
    }

    private void enhanceAuthenticationFromConfigFile(CommonAuthentication authenticationConfig) {
        //hack until authent config takes place in the database
        boolean found = true;
        int idx = 0;

        while (found) {
            String type = environment.getProperty("security.providers[" + idx + "].type");
            found = (type != null);
            if (found) {
                String clientId = environment.getProperty("security.providers[" + idx + "].clientId");
                if ("google".equals(type)) {
                    authenticationConfig.getGoogle().setClientId(clientId);
                } else if ("github".equals(type)) {
                    authenticationConfig.getGithub().setClientId(clientId);
                } else if ("oauth2".equals(type)) {
                    authenticationConfig.getOauth2().setClientId(clientId);
                }
            }
            idx++;
        }
    }

    private void enhanceFromConfigFile(PortalSettingsEntity portalConfigEntity) {
        enhanceAuthenticationFromConfigFile(portalConfigEntity.getAuthentication());
        final PortalReCaptcha reCaptcha = new PortalReCaptcha();
        reCaptcha.setEnabled(reCaptchaService.isEnabled());
        reCaptcha.setSiteKey(reCaptchaService.getSiteKey());
        portalConfigEntity.setReCaptcha(reCaptcha);
    }

    private void enhanceUrlFromService(final ExecutionContext executionContext, final PortalSettingsEntity portalConfigEntity) {
        String portalCustomUrl = installationAccessQueryService.getPortalUrl(executionContext.getEnvironmentId());
        if (portalCustomUrl != null && !portalCustomUrl.equals(portalConfigEntity.getPortal().getUrl())) {
            portalConfigEntity.getPortal().setUrl(portalCustomUrl);
            if (!portalCustomUrl.equals(InstallationAccessQueryService.DEFAULT_PORTAL_URL)) {
                portalConfigEntity.getMetadata().add(PortalSettingsEntity.METADATA_READONLY, Key.PORTAL_URL.key());
            }
        }
    }

    private void enhanceFromConfigFile(ConsoleSettingsEntity consoleSettingsEntity) {
        enhanceAuthenticationFromConfigFile(consoleSettingsEntity.getAuthentication());
        final ConsoleReCaptcha reCaptcha = new ConsoleReCaptcha();
        reCaptcha.setEnabled(reCaptchaService.isEnabled());
        reCaptcha.setSiteKey(reCaptchaService.getSiteKey());
        consoleSettingsEntity.setReCaptcha(reCaptcha);

        final Newsletter newsletter = new Newsletter();
        newsletter.setEnabled(newsletterService.isEnabled());
        consoleSettingsEntity.setNewsletter(newsletter);
    }

    private void enhanceUrlFromService(final ExecutionContext executionContext, final ConsoleSettingsEntity consoleConfigEntity) {
        String consoleCustomUrl = installationAccessQueryService.getConsoleUrl(executionContext.getOrganizationId());
        if (consoleCustomUrl != null && !consoleCustomUrl.equals(consoleConfigEntity.getManagement().getUrl())) {
            consoleConfigEntity.getManagement().setUrl(consoleCustomUrl);
            if (!consoleCustomUrl.equals(InstallationAccessQueryService.DEFAULT_PORTAL_URL)) {
                consoleConfigEntity.getMetadata().add(PortalSettingsEntity.METADATA_READONLY, Key.MANAGEMENT_URL.key());
            }
        }
    }

    private void hideForTrialInstance(final ConsoleSettingsEntity consoleConfigEntity) {
        if (Boolean.TRUE.equals(consoleConfigEntity.getTrialInstance().getEnabled())) {
            consoleConfigEntity.setEmail(null);
        }
    }

    @Override
    public void save(ExecutionContext executionContext, PortalSettingsEntity portalSettingsEntity) {
        rejectDefaultApplicationWhileLocked(portalSettingsEntity);
        portalAddressDomainService.validatePortalUrl(executionContext.getEnvironmentId(), portalSettingsEntity.getPortal().getUrl());
        Email storedEmail = loadStoredEmail(
            executionContext,
            new PortalSettingsEntity(),
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
        rejectSenderChangesWhileLocked(executionContext, portalSettingsEntity.getEmail(), storedEmail, false);
        validateSenderSettings(portalSettingsEntity.getEmail(), storedEmail, false);
        Object[] objects = getObjectArray(portalSettingsEntity);
        var previousPortalUrl = portalAddressDomainService.portalUrl(executionContext.getEnvironmentId());
        saveConfigByReference(
            executionContext,
            objects,
            executionContext.getEnvironmentId(),
            ParameterReferenceType.ENVIRONMENT,
            false,
            withInheritedSendersKept(
                keysLockedByInstallation(),
                portalSettingsEntity.getEmail(),
                storedEmail,
                executionContext.getEnvironmentId(),
                ParameterReferenceType.ENVIRONMENT
            )
        );
        // ParameterService memoizes each key for the request: forget the portal URL read above, so the saved one is resolved.
        GraviteeContext.getCurrentParameters().remove(Key.PORTAL_URL);
        ensureDefaultPortal(executionContext);
        portalAddressDomainService.followPortalUrl(executionContext.getEnvironmentId(), previousPortalUrl);
        defaultPortalDomainService.linkUnlinkedPortals(executionContext.getEnvironmentId());
    }

    /**
     * A default portal postponed for want of a resolvable URL is created as soon as the portal URL setting makes it
     * resolvable. An environment with several portals and no default one (the Automation API allows it) keeps its settings
     * saved.
     */
    private void ensureDefaultPortal(ExecutionContext executionContext) {
        try {
            defaultPortalDomainService.ensureDefault(executionContext.getOrganizationId(), executionContext.getEnvironmentId());
        } catch (SeveralPortalsInEnvironmentException e) {
            log.warn("No default portal ensured for environment [{}]: {}", executionContext.getEnvironmentId(), e.getMessage());
        }
    }

    @Override
    public void save(ExecutionContext executionContext, ConsoleSettingsEntity consoleSettingsEntity) {
        boolean trialInstance = isTrialInstance(consoleSettingsEntity);
        Email storedEmail = loadStoredEmail(
            executionContext,
            new ConsoleSettingsEntity(),
            executionContext.getOrganizationId(),
            ParameterReferenceType.ORGANIZATION
        );
        rejectSenderChangesWhileLocked(executionContext, consoleSettingsEntity.getEmail(), storedEmail, trialInstance);
        validateSenderSettings(consoleSettingsEntity.getEmail(), storedEmail, trialInstance);
        Object[] objects = getObjectArray(consoleSettingsEntity);
        saveConfigByReference(
            executionContext,
            objects,
            executionContext.getOrganizationId(),
            ParameterReferenceType.ORGANIZATION,
            trialInstance,
            withInheritedSendersKept(
                Set.of(),
                consoleSettingsEntity.getEmail(),
                storedEmail,
                executionContext.getOrganizationId(),
                ParameterReferenceType.ORGANIZATION
            )
        );
    }

    /**
     * The email settings currently in effect for the scope, read through the same path as the settings read, so the
     * comparison with the submitted values matches what the settings page was given.
     */
    private Email loadStoredEmail(
        ExecutionContext executionContext,
        AbstractCommonSettingsEntity freshSettings,
        String referenceId,
        ParameterReferenceType referenceType
    ) {
        loadConfigByReference(executionContext, new Object[] { freshSettings.getEmail() }, freshSettings, referenceId, referenceType);
        return freshSettings.getEmail();
    }

    /** Skips the keys this save does not persist, exactly as {@link #saveConfigByReference} does. */
    private void validateSenderSettings(Email submitted, Email stored, boolean trialInstance) {
        senderSettingsValidator.validateChanges(submitted, stored, key -> isNotPersisted(key, trialInstance));
    }

    /**
     * An organization without the branded sender feature keeps the platform sender. Only a new sender is refused:
     * unchanged values are sent back by every settings save, and clearing or removing one returns to the platform sender.
     */
    private void rejectSenderChangesWhileLocked(ExecutionContext executionContext, Email submitted, Email stored, boolean trialInstance) {
        if (!brandedSenderPolicy.isLocked(executionContext.getOrganizationId())) {
            return;
        }
        SenderSettingsValidator.SenderChanges changes = senderSettingsValidator.changes(submitted, stored, key ->
            isNotPersisted(key, trialInstance)
        );
        boolean newFrom = changes.fromChanged() && StringUtils.isNotBlank(submitted.getFrom());
        boolean newBrandedSender = !changes.newBrandedSenders().isEmpty();
        if (newFrom || newBrandedSender) {
            throw new ForbiddenFeatureException(LicenseDomainService.BRANDED_SENDER_FEATURE);
        }
    }

    private boolean isNotPersisted(Key key, boolean trialInstance) {
        return parameterService.isSystemConfigured(key) || (trialInstance && key.isHiddenForTrial());
    }

    private boolean isTrialInstance(ConsoleSettingsEntity consoleSettings) {
        return (
            consoleSettings.getTrialInstance() != null &&
            consoleSettings.getTrialInstance().getEnabled() != null &&
            consoleSettings.getTrialInstance().getEnabled()
        );
    }

    private void saveConfigByReference(
        ExecutionContext executionContext,
        Object[] objects,
        String referenceId,
        ParameterReferenceType referenceType,
        boolean isTrialInstance,
        Set<Key> keysKeptAsStored
    ) {
        for (Object settings : objects) {
            for (Field field : parameterFieldsToSave(settings, isTrialInstance)) {
                saveParameter(executionContext, settings, field, referenceId, referenceType, keysKeptAsStored);
            }
        }
    }

    private List<Field> parameterFieldsToSave(Object settings, boolean isTrialInstance) {
        return Arrays.stream(settings.getClass().getDeclaredFields())
            .filter(field -> field.isAnnotationPresent(ParameterKey.class))
            .filter(field -> !(isTrialInstance && field.getAnnotation(ParameterKey.class).value().isHiddenForTrial()))
            .toList();
    }

    private void saveParameter(
        ExecutionContext executionContext,
        Object settings,
        Field field,
        String referenceId,
        ParameterReferenceType referenceType,
        Set<Key> keysKeptAsStored
    ) {
        ParameterKey parameterKey = field.getAnnotation(ParameterKey.class);
        boolean accessible = field.isAccessible();
        field.setAccessible(true);
        try {
            Object value = field.get(settings);
            if (!isKeptAsStored(parameterKey, value, keysKeptAsStored)) {
                saveValue(executionContext, parameterKey, field.getType(), value, referenceId, referenceType);
            }
        } catch (IllegalAccessException e) {
            log.error("Unable to set parameter {}. Use the default value", parameterKey.value().key(), e);
        } finally {
            field.setAccessible(accessible);
        }
    }

    private void saveValue(
        ExecutionContext executionContext,
        ParameterKey parameterKey,
        Class<?> type,
        Object value,
        String referenceId,
        ParameterReferenceType referenceType
    ) {
        if (Enabled.class.isAssignableFrom(type)) {
            final String stored = value == null ? null : Boolean.toString(((Enabled) value).isEnabled());
            parameterService.save(executionContext, parameterKey.value(), stored, referenceId, referenceType);
        } else if (Boolean.class.isAssignableFrom(type)) {
            final String stored = value == null ? null : Boolean.toString((Boolean) value);
            parameterService.save(executionContext, parameterKey.value(), stored, referenceId, referenceType);
        } else if (Integer.class.isAssignableFrom(type)) {
            final String stored = value == null ? null : Integer.toString((Integer) value);
            parameterService.save(executionContext, parameterKey.value(), stored, referenceId, referenceType);
        } else if (Double.class.isAssignableFrom(type)) {
            final String stored = value == null ? null : Double.toString((Double) value);
            parameterService.save(executionContext, parameterKey.value(), stored, referenceId, referenceType);
        } else if (Long.class.isAssignableFrom(type)) {
            final String stored = value == null ? null : Long.toString((Long) value);
            parameterService.save(executionContext, parameterKey.value(), stored, referenceId, referenceType);
        } else if (List.class.isAssignableFrom(type)) {
            parameterService.save(executionContext, parameterKey.value(), (List) value, referenceId, referenceType);
        } else if (Map.class.isAssignableFrom(type)) {
            parameterService.save(executionContext, parameterKey.value(), (Map) value, referenceId, referenceType);
        } else if (!parameterKey.sensitive() || !SENSITIVE_VALUE.equals(value)) {
            parameterService.save(executionContext, parameterKey.value(), (String) value, referenceId, referenceType);
        }
    }

    private boolean isKeptAsStored(ParameterKey parameterKey, Object value, Set<Key> keysKeptAsStored) {
        return keysKeptAsStored.contains(parameterKey.value()) || (parameterKey.keepWhenAbsent() && value == null);
    }

    /**
     * The settings pages send back the From and the branded senders they display even when they are inherited. Storing
     * them would pin today's inherited value at this scope, so the scope would stop following the Organization or
     * email.default_from.
     */
    private Set<Key> withInheritedSendersKept(
        Set<Key> keysKeptAsStored,
        Email submitted,
        Email inEffect,
        String referenceId,
        ParameterReferenceType referenceType
    ) {
        Set<Key> keys = new HashSet<>(keysKeptAsStored);
        if (
            submitted.getFrom() != null &&
            submitted.getFrom().equals(inEffect.getFrom()) &&
            !parameterService.existsOnScope(Key.EMAIL_FROM, referenceId, referenceType)
        ) {
            keys.add(Key.EMAIL_FROM);
        }
        if (
            submitted.getBrandedSenders().equals(inEffect.getBrandedSenders()) &&
            !parameterService.existsOnScope(Key.EMAIL_BRANDED_SENDERS, referenceId, referenceType)
        ) {
            keys.add(Key.EMAIL_BRANDED_SENDERS);
        }
        return keys;
    }

    private Set<Key> keysLockedByInstallation() {
        return defaultApplicationCreationPolicy.isLockedByInstallation() ? Set.of(Key.APPLICATION_DEFAULT_APPLICATION_ENABLED) : Set.of();
    }

    private void applyInstallationLocks(PortalSettingsEntity portalSettingsEntity) {
        if (defaultApplicationCreationPolicy.isLockedByInstallation()) {
            portalSettingsEntity
                .getMetadata()
                .add(PortalSettingsEntity.METADATA_READONLY, Key.APPLICATION_DEFAULT_APPLICATION_ENABLED.key());
            portalSettingsEntity.getApplication().setDefaultApplication(new Enabled(false));
        }
    }

    private void rejectDefaultApplicationWhileLocked(PortalSettingsEntity portalSettingsEntity) {
        Enabled defaultApplication = portalSettingsEntity.getApplication().getDefaultApplication();
        if (defaultApplicationCreationPolicy.isLockedByInstallation() && defaultApplication != null && defaultApplication.isEnabled()) {
            throw new DefaultApplicationCreationLockedException();
        }
    }

    private Object[] getObjectArray(PortalSettingsEntity portalConfigEntity) {
        return new Object[] {
            portalConfigEntity,
            // Common config
            portalConfigEntity.getEmail(),
            portalConfigEntity.getEmail().getProperties(),
            // Portal Config
            portalConfigEntity.getAnalytics(),
            portalConfigEntity.getApi(),
            portalConfigEntity.getApiProduct(),
            portalConfigEntity.getApiScore(),
            portalConfigEntity.getApiQualityMetrics(),
            portalConfigEntity.getApiReview(),
            portalConfigEntity.getApplication(),
            portalConfigEntity.getApplication().getRegistration(),
            portalConfigEntity.getApplication().getTypes(),
            portalConfigEntity.getAuthentication(),
            portalConfigEntity.getAuthentication().getGithub(),
            portalConfigEntity.getAuthentication().getGoogle(),
            portalConfigEntity.getAuthentication().getOauth2(),
            portalConfigEntity.getCompany(),
            portalConfigEntity.getCors(),
            portalConfigEntity.getDocumentation(),
            portalConfigEntity.getOpenAPIDocViewer(),
            portalConfigEntity.getOpenAPIDocViewer().getOpenAPIDocType(),
            portalConfigEntity.getPlan(),
            portalConfigEntity.getPlan().getSecurity(),
            portalConfigEntity.getPlan().getSecurity().getApiKeyRenewal(),
            portalConfigEntity.getPortal(),
            portalConfigEntity.getPortal().getApis(),
            portalConfigEntity.getPortal().getAnalytics(),
            portalConfigEntity.getPortal().getRating(),
            portalConfigEntity.getPortal().getRating().getComment(),
            portalConfigEntity.getPortal().getUploadMedia(),
            portalConfigEntity.getPortal().getUserCreation(),
            portalConfigEntity.getPortalNext(),
            portalConfigEntity.getPortalNext().getApplications().getMembership(),
            portalConfigEntity.getPortalNext().getBanner(),
            portalConfigEntity.getPortalNext().getBanner().getPrimaryButton(),
            portalConfigEntity.getPortalNext().getBanner().getSecondaryButton(),
            portalConfigEntity.getPortalNext().getCatalog(),
            portalConfigEntity.getReCaptcha(),
            portalConfigEntity.getScheduler(),
            portalConfigEntity.getDashboards(),
            portalConfigEntity.getDashboards().getApiStatus(),
            portalConfigEntity.getLogging(),
            portalConfigEntity.getLogging().getAudit(),
            portalConfigEntity.getLogging().getAudit().getTrail(),
            portalConfigEntity.getLogging().getUser(),
            portalConfigEntity.getLogging().getMessageSampling(),
            portalConfigEntity.getLogging().getMessageSampling().getCount(),
            portalConfigEntity.getLogging().getMessageSampling().getProbabilistic(),
            portalConfigEntity.getLogging().getMessageSampling().getTemporal(),
            portalConfigEntity.getLogging().getMessageSampling().getWindowedCount(),
            portalConfigEntity.getKafkaPortRouting(),
        };
    }

    private Object[] getObjectArray(ConsoleSettingsEntity consoleConfigEntity) {
        return new Object[] {
            consoleConfigEntity,
            // Common config
            consoleConfigEntity.getEmail(),
            consoleConfigEntity.getEmail().getProperties(),
            // Console Config
            consoleConfigEntity.getAlert(),
            consoleConfigEntity.getAuthentication(),
            consoleConfigEntity.getAuthentication().getGithub(),
            consoleConfigEntity.getAuthentication().getGoogle(),
            consoleConfigEntity.getAuthentication().getOauth2(),
            consoleConfigEntity.getCors(),
            consoleConfigEntity.getReCaptcha(),
            consoleConfigEntity.getScheduler(),
            consoleConfigEntity.getAnalyticsPendo(),
            consoleConfigEntity.getLogging(),
            consoleConfigEntity.getLogging().getAudit(),
            consoleConfigEntity.getLogging().getAudit().getTrail(),
            consoleConfigEntity.getLogging().getUser(),
            consoleConfigEntity.getLogging().getMessageSampling(),
            consoleConfigEntity.getLogging().getMessageSampling().getCount(),
            consoleConfigEntity.getLogging().getMessageSampling().getProbabilistic(),
            consoleConfigEntity.getLogging().getMessageSampling().getTemporal(),
            consoleConfigEntity.getLogging().getMessageSampling().getWindowedCount(),
            consoleConfigEntity.getMaintenance(),
            consoleConfigEntity.getManagement(),
            consoleConfigEntity.getNewsletter(),
            consoleConfigEntity.getV4EmulationEngine(),
            consoleConfigEntity.getAlertEngine(),
            consoleConfigEntity.getLicenseExpirationNotification(),
            consoleConfigEntity.getTrialInstance(),
            consoleConfigEntity.getFederation(),
            consoleConfigEntity.getCloudHosted(),
            consoleConfigEntity.getUserGroup(),
            consoleConfigEntity.getElGen(),
            consoleConfigEntity.getKafkaConsole(),
        };
    }
}
