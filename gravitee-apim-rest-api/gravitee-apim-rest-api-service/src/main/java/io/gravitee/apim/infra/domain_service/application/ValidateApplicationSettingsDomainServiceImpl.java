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
package io.gravitee.apim.infra.domain_service.application;

import static io.gravitee.repository.management.model.Application.METADATA_CLIENT_ID;
import static io.gravitee.repository.management.model.ApplicationStatus.*;

import io.gravitee.apim.core.application.domain_service.ValidateApplicationSettingsDomainService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.integration.model.MtlsRegistrationPrefix;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.core.utils.StringUtils;
import io.gravitee.common.util.KeyStoreUtils;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.configuration.application.ApplicationGrantTypeEntity;
import io.gravitee.rest.api.model.configuration.application.ApplicationTypeEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import io.gravitee.rest.api.service.exceptions.ApplicationClientIdException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationTypeException;
import java.net.MalformedURLException;
import java.net.URI;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import joptsimple.internal.Strings;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Service
public class ValidateApplicationSettingsDomainServiceImpl implements ValidateApplicationSettingsDomainService {

    private final ApplicationRepository applicationRepository;
    private final ApplicationTypeService applicationTypeService;
    private final ParameterService parameterService;
    private final ClientCertificateValidationDomainService clientCertificateValidationDomainService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final ApplicationService applicationService;
    private final FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Autowired
    public ValidateApplicationSettingsDomainServiceImpl(
        @Lazy ApplicationRepository applicationRepository,
        ApplicationTypeService applicationTypeService,
        ParameterService parameterService,
        ClientCertificateValidationDomainService clientCertificateValidationDomainService,
        ClientCertificateCrudService clientCertificateCrudService,
        @Lazy ApplicationService applicationService,
        FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService
    ) {
        this.applicationRepository = applicationRepository;
        this.applicationTypeService = applicationTypeService;
        this.parameterService = parameterService;
        this.clientCertificateValidationDomainService = clientCertificateValidationDomainService;
        this.clientCertificateCrudService = clientCertificateCrudService;
        this.applicationService = applicationService;
        this.federatedMtlsCertificateRulesDomainService = federatedMtlsCertificateRulesDomainService;
    }

    /**
     * Rules disabled; test setups owned by another team only (the application CRD use case test and the Automation
     * API test configuration build this validator by hand). Remove it once they pass the federated mTLS certificate
     * rules.
     */
    public ValidateApplicationSettingsDomainServiceImpl(
        ApplicationRepository applicationRepository,
        ApplicationTypeService applicationTypeService,
        ParameterService parameterService,
        ClientCertificateValidationDomainService clientCertificateValidationDomainService,
        ClientCertificateCrudService clientCertificateCrudService,
        ApplicationService applicationService
    ) {
        this(
            applicationRepository,
            applicationTypeService,
            parameterService,
            clientCertificateValidationDomainService,
            clientCertificateCrudService,
            applicationService,
            null
        );
    }

    @Override
    public Result<Input> validateAndSanitize(Input input) {
        if (input.settings() == null) {
            // treat missing settings as a valid simple application to allow creation without explicit configuration
            var sanitized = input.sanitized(ApplicationSettings.builder().app(new SimpleApplicationSettings()).build());
            // The update then sets an application without client id, and the certificate sync removes every active
            // certificate, as for settings without TLS
            var errors = new ArrayList<Error>();
            if (input.applicationId() != null) {
                validateClientIdRemoval(input).ifPresent(errors::add);
            }
            errors.addAll(validateFederatedMtlsRules(input.applicationId(), null));
            return Result.ofBoth(sanitized, errors);
        }

        if (countSettingsKinds(input.settings()) != 1) {
            return Result.ofBoth(input, List.of(Error.severe("%s", new InvalidApplicationTypeException().getMessage())));
        }

        var errors = new ArrayList<Error>();
        var sanitizedBuilder = input.settings().toBuilder();

        if (input.settings().getApp() != null) {
            validateSimpleSettings(input, sanitizedBuilder, errors);
        } else if (input.settings().getOauth() != null) {
            validateOAuthSettings(input, sanitizedBuilder, errors);
        }

        if (input.settings().getTls() != null) {
            errors.addAll(validateTlsSettings(input, input.settings().getTls()));
        }

        if (errors.stream().noneMatch(Error::isSevere)) {
            errors.addAll(validateFederatedMtlsRules(input.applicationId(), input.settings().getTls()));
        }

        return Result.ofBoth(input.sanitized(sanitizedBuilder.build()), errors);
    }

    // As the import's application service counts them
    private static long countSettingsKinds(ApplicationSettings settings) {
        return Stream.of(settings.getApp(), settings.getOauth(), settings.getAgent()).filter(Objects::nonNull).count();
    }

    private void validateSimpleSettings(Input input, ApplicationSettings.ApplicationSettingsBuilder sanitizedBuilder, List<Error> errors) {
        var simpleSettings = input.settings().getApp().toBuilder().build();

        if (StringUtils.isNotEmpty(simpleSettings.getClientId())) {
            errors.addAll(validateClientId(input.auditInfo().environmentId(), input.applicationId(), simpleSettings));
        } else if (input.applicationId() != null) {
            validateClientIdRemoval(input).ifPresent(errors::add);
        }

        sanitizedBuilder.app(simpleSettings);
    }

    // The update refuses it with the same rule
    private Optional<Error> validateClientIdRemoval(Input input) {
        try {
            applicationService.refuseClientIdRemovalWithSubscriptions(
                new ExecutionContext(input.auditInfo().organizationId(), input.auditInfo().environmentId()),
                input.applicationId()
            );
            return Optional.empty();
        } catch (ApplicationClientIdException e) {
            return Optional.of(Error.severe("%s", e.getMessage()));
        }
    }

    private void validateOAuthSettings(Input input, ApplicationSettings.ApplicationSettingsBuilder sanitizedBuilder, List<Error> errors) {
        var oauthSettings = input.settings().getOauth().toBuilder().build();

        if (!isClientRegistrationEnabled(input.auditInfo())) {
            errors.add(
                Error.severe(
                    "configuring OAuth requires client registration to be enabled on environment [%s]",
                    input.auditInfo().environmentId()
                )
            );
        }

        var appType = applicationTypeService.getApplicationType(oauthSettings.getApplicationType());
        errors.addAll(validateGrantTypes(appType, oauthSettings));
        errors.addAll(validateRedirectURIs(appType, oauthSettings));
        oauthSettings.setResponseTypes(getResponseTypes(appType, oauthSettings));
        sanitizedBuilder.oauth(oauthSettings);
    }

    private List<Error> validateTlsSettings(Input input, TlsSettings tls) {
        var errors = new ArrayList<Error>();
        boolean hasSingle = StringUtils.isNotEmpty(tls.getClientCertificate());
        boolean hasList = CollectionUtils.isNotEmpty(tls.getClientCertificates());

        if (hasSingle && hasList) {
            errors.add(Error.severe("cannot set both clientCertificate and clientCertificates, use clientCertificates only"));
            return errors;
        }

        if (!hasSingle && !hasList) {
            return errors;
        }

        var existingCerts = loadExistingCertificates(input);

        if (hasSingle) {
            errors.add(Error.warning("clientCertificate is deprecated, use clientCertificates instead"));
            errors.addAll(
                validateCertificateCreation(
                    input,
                    new CreateClientCertificate("certificate", null, null, tls.getClientCertificate()),
                    existingCerts
                )
            );
        } else {
            Set<String> fingerprints = new java.util.HashSet<>();
            for (var cert : tls.getClientCertificates()) {
                var parsed = validateCertificatePem(cert.certificate());
                if (parsed.errors().stream().anyMatch(Error::isSevere)) {
                    continue;
                }
                if (!fingerprints.add(fingerprint(cert.certificate()))) {
                    errors.add(Error.severe("client certificate content must be unique"));
                    return errors;
                }
            }
            for (var cert : tls.getClientCertificates()) {
                errors.addAll(validateCertificateCreation(input, cert, existingCerts));
            }
        }

        return errors;
    }

    /**
     * The certificates this spec leaves on the application, as the application update's certificate sync writes them:
     * active certificates missing from the spec are deleted (all of them when the spec has no TLS settings), the
     * others re-dated, new ones created, and scheduled ones kept.
     */
    private List<Error> validateFederatedMtlsRules(String applicationId, TlsSettings tls) {
        if (federatedMtlsCertificateRulesDomainService == null || applicationId == null) {
            return List.of();
        }
        var before = clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END,
            ClientCertificateStatus.SCHEDULED
        );
        Map<String, ClientCertificate> activeByFingerprint = before
            .stream()
            .filter(c -> c.status() != ClientCertificateStatus.SCHEDULED)
            .collect(Collectors.toMap(this::fingerprintOf, c -> c, (a, b) -> a));
        var after = new ArrayList<>(
            before
                .stream()
                .filter(c -> c.status() == ClientCertificateStatus.SCHEDULED)
                .toList()
        );
        var created = new ArrayList<ClientCertificate>();
        var redated = new ArrayList<ClientCertificate>();

        for (var incoming : incomingCertificates(tls)) {
            var info = clientCertificateValidationDomainService.validate(incoming.certificate());
            var existing = activeByFingerprint.get(info.fingerprint());
            if (
                existing != null &&
                Objects.equals(existing.startsAt(), incoming.startsAt()) &&
                Objects.equals(existing.endsAt(), incoming.endsAt())
            ) {
                after.add(existing);
                continue;
            }
            var certificate = existing != null
                ? new ClientCertificate(
                    existing.id(),
                    existing.crossId(),
                    applicationId,
                    incoming.name(),
                    incoming.startsAt(),
                    incoming.endsAt(),
                    existing.createdAt(),
                    existing.updatedAt(),
                    existing.certificate(),
                    existing.certificateExpiration(),
                    existing.subject(),
                    existing.issuer(),
                    existing.fingerprint(),
                    existing.environmentId(),
                    existing.status()
                )
                : new ClientCertificate(
                    null,
                    null,
                    applicationId,
                    incoming.name(),
                    incoming.startsAt(),
                    incoming.endsAt(),
                    null,
                    null,
                    incoming.certificate(),
                    info.certificateExpiration(),
                    info.subject(),
                    info.issuer(),
                    info.fingerprint(),
                    null,
                    null
                );
            after.add(certificate);
            (existing != null ? redated : created).add(certificate);
        }

        return federatedMtlsCertificateRulesDomainService
            .writeViolations(applicationId, before, after, created, redated)
            .stream()
            .map(violation -> Error.severe("%s", violation))
            .toList();
    }

    private static List<CreateClientCertificate> incomingCertificates(TlsSettings tls) {
        if (tls == null) {
            return List.of();
        }
        if (CollectionUtils.isNotEmpty(tls.getClientCertificates())) {
            return tls.getClientCertificates();
        }
        if (StringUtils.isNotEmpty(tls.getClientCertificate())) {
            return List.of(new CreateClientCertificate("certificate", null, null, tls.getClientCertificate()));
        }
        return List.of();
    }

    private List<ClientCertificate> loadExistingCertificates(Input input) {
        if (input.applicationId() == null) {
            return List.of();
        }
        return clientCertificateCrudService.findByApplicationIdAndStatuses(
            input.applicationId(),
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END
        );
    }

    private List<Error> validateCertificateCreation(Input input, CreateClientCertificate cert, List<ClientCertificate> existingCerts) {
        var errors = new ArrayList<>(validateCertificateEntry(cert));
        if (errors.stream().anyMatch(Error::isSevere)) {
            return errors;
        }
        if (!requiresCreationValidation(cert.certificate(), existingCerts)) {
            return errors;
        }
        try {
            clientCertificateValidationDomainService.validateForCreation(
                new ClientCertificate(cert.name(), cert.certificate(), cert.startsAt(), cert.endsAt()),
                input.auditInfo().environmentId(),
                input.applicationId()
            );
        } catch (AbstractManagementException e) {
            errors.add(Error.severe(e.getMessage()));
        }
        return errors;
    }

    private boolean requiresCreationValidation(String certificatePem, List<ClientCertificate> existingCerts) {
        if (CollectionUtils.isEmpty(existingCerts)) {
            return true;
        }
        var incomingFingerprint = fingerprint(certificatePem);
        return existingCerts.stream().noneMatch(cert -> incomingFingerprint.equals(fingerprintOf(cert)));
    }

    private String fingerprintOf(ClientCertificate certificate) {
        if (StringUtils.isNotEmpty(certificate.fingerprint())) {
            return certificate.fingerprint();
        }
        return fingerprint(certificate.certificate());
    }

    private String fingerprint(String certificatePem) {
        return clientCertificateValidationDomainService.validate(certificatePem).fingerprint();
    }

    private List<Error> validateCertificateEntry(CreateClientCertificate cert) {
        var errors = new ArrayList<Error>();
        var parsed = validateCertificatePem(cert.certificate());
        errors.addAll(parsed.errors());

        if (cert.startsAt() != null && cert.endsAt() != null && !cert.startsAt().before(cert.endsAt())) {
            errors.add(Error.severe("certificate [%s]: startsAt must be before endsAt", cert.name()));
        }

        if (cert.endsAt() != null && parsed.certificate() != null && cert.endsAt().after(parsed.certificate().getNotAfter())) {
            errors.add(Error.warning("certificate [%s]: endsAt is after certificate expiration date", cert.name()));
        }

        return errors;
    }

    private record CertificateParseResult(List<Error> errors, X509Certificate certificate) {
        static CertificateParseResult ofErrors(List<Error> errors) {
            return new CertificateParseResult(errors, null);
        }

        static CertificateParseResult of(X509Certificate cert) {
            return new CertificateParseResult(List.of(), cert);
        }
    }

    private CertificateParseResult validateCertificatePem(String pem) {
        Certificate[] certificates;
        try {
            certificates = KeyStoreUtils.loadPemCertificates(pem);
        } catch (Exception e) {
            return CertificateParseResult.ofErrors(List.of(Error.severe("certificate is not a valid PEM")));
        }

        if (certificates == null || certificates.length == 0) {
            return CertificateParseResult.ofErrors(List.of(Error.severe("certificate is empty")));
        }

        var x509 = (X509Certificate) certificates[0];
        if (x509.getBasicConstraints() != -1) {
            return CertificateParseResult.ofErrors(List.of(Error.severe("certificate is a CA certificate")));
        }

        return CertificateParseResult.of(x509);
    }

    private List<Error> validateGrantTypes(ApplicationTypeEntity type, OAuthClientSettings settings) {
        var allowedGrantTypes = getAllowedGrantTypes(type);
        var mandatoryGrantTypes = getMandatoryGrantTypes(type);
        var grantTypes = new ArrayList<>(settings.getGrantTypes());
        if (CollectionUtils.isEmpty(grantTypes)) {
            return List.of(
                Error.severe(
                    "OAuth application of type [%s] must have at least one of [%s] as a grant type",
                    type.getName(),
                    Strings.join(allowedGrantTypes, ",")
                )
            );
        }
        if (!grantTypes.containsAll(mandatoryGrantTypes)) {
            return List.of(
                Error.severe(
                    "OAuth application of type [%s] must have at least [%s] as a grant type",
                    type.getName(),
                    Strings.join(mandatoryGrantTypes, ",")
                )
            );
        }
        grantTypes.removeAll(allowedGrantTypes);
        if (CollectionUtils.isNotEmpty(grantTypes)) {
            return List.of(
                Error.severe("unknown grant types [%s] for OAuth application of type [%s]", Strings.join(grantTypes, ","), type.getName())
            );
        }
        return List.of();
    }

    private List<Error> validateRedirectURIs(ApplicationTypeEntity type, OAuthClientSettings settings) {
        var redirectURIs = settings.getRedirectUris();

        if (Boolean.TRUE.equals(type.getRequires_redirect_uris()) && CollectionUtils.isEmpty(redirectURIs)) {
            return List.of(Error.severe("application type [%s] requires redirect URIs to be defined", type.getName()));
        }

        if (CollectionUtils.isEmpty(redirectURIs)) {
            settings.setRedirectUris(List.of());
            return List.of();
        }

        var errors = new ArrayList<Error>();
        for (var uri : redirectURIs) {
            try {
                var validURL = URI.create(uri).toURL();
                log.debug("redirect URI [{}] has been validated", validURL);
            } catch (IllegalArgumentException | MalformedURLException e) {
                errors.add(Error.severe("invalid redirect URI [%s]", uri));
            }
        }

        return errors;
    }

    private List<String> getAllowedGrantTypes(ApplicationTypeEntity type) {
        return type.getAllowed_grant_types() == null
            ? List.of()
            : type.getAllowed_grant_types().stream().map(ApplicationGrantTypeEntity::getType).toList();
    }

    private List<String> getMandatoryGrantTypes(ApplicationTypeEntity type) {
        return type.getMandatory_grant_types() == null
            ? List.of()
            : type.getMandatory_grant_types().stream().map(ApplicationGrantTypeEntity::getType).toList();
    }

    private List<String> getResponseTypes(ApplicationTypeEntity type, OAuthClientSettings settings) {
        return type
            .getAllowed_grant_types()
            .stream()
            .filter(grantType -> settings.getGrantTypes().contains(grantType.getType()))
            .map(ApplicationGrantTypeEntity::getResponse_types)
            .flatMap(Collection::stream)
            .distinct()
            .toList();
    }

    private boolean isClientRegistrationEnabled(AuditInfo auditInfo) {
        return parameterService.findAsBoolean(
            new ExecutionContext(auditInfo.organizationId(), auditInfo.environmentId()),
            Key.APPLICATION_REGISTRATION_ENABLED,
            auditInfo.environmentId(),
            ParameterReferenceType.ENVIRONMENT
        );
    }

    private List<Error> validateClientId(String environmentId, String applicationId, SimpleApplicationSettings settings) {
        try {
            var clientId = settings.getClientId();
            var allActiveApps = applicationRepository.findAllByEnvironment(environmentId, ACTIVE);

            if (MtlsRegistrationPrefix.isReserved(clientId)) {
                var storedClientId = allActiveApps
                    .stream()
                    .filter(app -> app.getId().equals(applicationId) && app.getMetadata() != null)
                    .map(app -> app.getMetadata().get(METADATA_CLIENT_ID))
                    .filter(Objects::nonNull)
                    .findFirst();
                if (!storedClientId.map(clientId::equals).orElse(false)) {
                    return List.of(
                        Error.severe(
                            "client id [%s] starts with [%s], which is reserved for federated mTLS registrations",
                            clientId,
                            MtlsRegistrationPrefix.RESERVED_PREFIX
                        )
                    );
                }
            }

            var activeApps = allActiveApps
                .stream()
                .filter(app -> !app.getId().equals(applicationId))
                .toList();

            for (var app : activeApps) {
                if (app.getMetadata() != null && clientId.equals(app.getMetadata().get(METADATA_CLIENT_ID))) {
                    return List.of(
                        Error.severe(
                            "client id [%s] is already defined for application [%s] with id [%s] on environment [%s]",
                            settings.getClientId(),
                            app.getName(),
                            app.getId(),
                            environmentId
                        )
                    );
                }
            }
            return List.of();
        } catch (TechnicalException e) {
            log.error("unable to find active applications", e);
            throw new TechnicalDomainException(e.getMessage());
        }
    }
}
