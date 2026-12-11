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

import static io.gravitee.apim.core.utils.UrlOrigins.sameOrigin;

import io.gravitee.apim.core.am_connection.exception.AmConnectionTokenRequiredException;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.AmConnectionRepository;
import io.gravitee.repository.management.model.AmConnection;
import io.gravitee.rest.api.model.AmConnectionEntity;
import io.gravitee.rest.api.service.AmConnectionService;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.security.GeneralSecurityException;
import java.util.Date;
import java.util.Optional;
import java.util.function.Function;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class AmConnectionServiceImpl implements AmConnectionService {

    private final AmConnectionRepository amConnectionRepository;
    private final DataEncryptor dataEncryptor;

    public AmConnectionServiceImpl(
        @Lazy AmConnectionRepository amConnectionRepository,
        @Qualifier("apiPropertiesEncryptor") DataEncryptor dataEncryptor
    ) {
        this.amConnectionRepository = amConnectionRepository;
        this.dataEncryptor = dataEncryptor;
    }

    @Override
    public Optional<AmConnectionEntity> findByOrganizationId(String organizationId) {
        return find(organizationId, this::toEntity);
    }

    @Override
    public Optional<AmConnectionEntity> findByOrganizationIdWithoutToken(String organizationId) {
        return find(organizationId, model -> toEntity(model, null));
    }

    private Optional<AmConnectionEntity> find(String organizationId, Function<AmConnection, AmConnectionEntity> toEntity) {
        try {
            return amConnectionRepository.findByOrganizationId(organizationId).map(toEntity);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Failed to find am connection for organization " + organizationId, e);
        }
    }

    @Override
    public boolean hasToken(String organizationId) {
        try {
            return amConnectionRepository
                .findByOrganizationId(organizationId)
                .map(AmConnection::getServiceAccountAccessTokenEncrypted)
                .filter(StringUtils::hasText)
                .isPresent();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Failed to read am connection for organization " + organizationId, e);
        }
    }

    @Override
    public AmConnectionEntity save(String organizationId, AmConnectionEntity entity) {
        try {
            // find-then-create/update is not atomic; two concurrent first saves for the same org can
            // both take the create path and hit a PK violation. Acceptable for this rare admin endpoint.
            Optional<AmConnection> existing = amConnectionRepository.findByOrganizationId(organizationId);
            requireTokenForNewOrigin(entity, existing.orElse(null));

            AmConnection model = new AmConnection();
            model.setOrganizationId(organizationId);
            model.setBaseUrl(stripTrailingSlashes(entity.getBaseUrl()));
            model.setAmOrganizationId(entity.getAmOrganizationId());
            model.setEnvironmentId(entity.getEnvironmentId());
            model.setDefaultDomainId(entity.getDefaultDomainId());
            model.setDefaultDomainHrid(entity.getDefaultDomainHrid());
            model.setGatewayUrl(entity.getGatewayUrl());
            model.setServiceAccountAccessTokenEncrypted(encryptOrPreserve(entity.getServiceAccountAccessToken(), existing.orElse(null)));
            model.setUpdatedAt(new Date());

            AmConnection saved = existing.isPresent() ? amConnectionRepository.update(model) : amConnectionRepository.create(model);
            String token = entity.getServiceAccountAccessToken();
            return toEntity(saved, StringUtils.hasText(token) ? token : null);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Failed to save am connection for organization " + organizationId, e);
        }
    }

    @Override
    public void delete(String organizationId) {
        try {
            amConnectionRepository.delete(organizationId);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Failed to delete am connection for organization " + organizationId, e);
        }
    }

    private static void requireTokenForNewOrigin(AmConnectionEntity entity, AmConnection existing) {
        if (
            entity.getServiceAccountAccessToken() == null &&
            existing != null &&
            StringUtils.hasText(existing.getServiceAccountAccessTokenEncrypted()) &&
            !sameOrigin(existing.getBaseUrl(), entity.getBaseUrl())
        ) {
            throw new AmConnectionTokenRequiredException();
        }
    }

    private String encryptOrPreserve(String plaintextToken, AmConnection existing) {
        if (plaintextToken == null) {
            return existing == null ? null : existing.getServiceAccountAccessTokenEncrypted();
        }
        if (!StringUtils.hasText(plaintextToken)) {
            return null;
        }
        try {
            return dataEncryptor.encrypt(plaintextToken);
        } catch (GeneralSecurityException e) {
            log.warn(
                "Failed to encrypt the AM service account token — check the length of api.properties.encryption.secret on the rest-api: {}",
                e.getMessage(),
                e
            );
            throw new TechnicalManagementException(
                "Failed to encrypt the AM service account token — check the property-encryption secret (api.properties.encryption.secret) on the rest-api, it must be 16, 24 or 32 bytes. Cause: " +
                    e.getMessage(),
                e
            );
        }
    }

    private AmConnectionEntity toEntity(AmConnection model) {
        return toEntity(model, decryptOrNull(model.getServiceAccountAccessTokenEncrypted()));
    }

    private static AmConnectionEntity toEntity(AmConnection model, String token) {
        AmConnectionEntity entity = new AmConnectionEntity();
        entity.setOrganizationId(model.getOrganizationId());
        entity.setBaseUrl(model.getBaseUrl());
        entity.setServiceAccountAccessToken(token);
        entity.setAmOrganizationId(model.getAmOrganizationId());
        entity.setEnvironmentId(model.getEnvironmentId());
        entity.setDefaultDomainId(model.getDefaultDomainId());
        entity.setDefaultDomainHrid(model.getDefaultDomainHrid());
        entity.setGatewayUrl(model.getGatewayUrl());
        entity.setUpdatedAt(model.getUpdatedAt());
        return entity;
    }

    private String decryptOrNull(String ciphertext) {
        if (!StringUtils.hasText(ciphertext)) {
            return null;
        }
        try {
            return dataEncryptor.decrypt(ciphertext);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            log.warn(
                "Failed to decrypt the AM service account token — check the length of api.properties.encryption.secret on the rest-api: {}",
                e.getMessage(),
                e
            );
            throw new TechnicalManagementException(
                "Failed to decrypt the AM service account token — check the property-encryption secret (api.properties.encryption.secret) on the rest-api, it must be 16, 24 or 32 bytes. Cause: " +
                    e.getMessage(),
                e
            );
        }
    }

    private static String stripTrailingSlashes(String baseUrl) {
        return baseUrl == null ? null : baseUrl.replaceAll("/+$", "");
    }
}
