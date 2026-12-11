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
package io.gravitee.rest.api.service.impl.configuration.identity;

import static io.gravitee.repository.management.model.Audit.AuditProperties.IDENTITY_PROVIDER;
import static io.gravitee.repository.management.model.IdentityProvider.AuditEvent.IDENTITY_PROVIDER_CREATED;
import static io.gravitee.repository.management.model.IdentityProvider.AuditEvent.IDENTITY_PROVIDER_DELETED;
import static io.gravitee.repository.management.model.IdentityProvider.AuditEvent.IDENTITY_PROVIDER_UPDATED;
import static io.gravitee.rest.api.model.configuration.identity.IdentityProviderClientSecret.CLIENT_SECRET;
import static io.gravitee.rest.api.model.configuration.identity.IdentityProviderClientSecret.withoutClientSecret;
import static java.util.Collections.singletonMap;

import io.gravitee.apim.core.user.model.IdpSource;
import io.gravitee.common.utils.IdGenerator;
import io.gravitee.el.spel.SpelExpressionParser;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.IdentityProviderRepository;
import io.gravitee.repository.management.model.IdentityProvider;
import io.gravitee.repository.management.model.IdentityProviderType;
import io.gravitee.rest.api.model.configuration.identity.GroupMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.IdentityProviderActivationReferenceType;
import io.gravitee.rest.api.model.configuration.identity.IdentityProviderEntity;
import io.gravitee.rest.api.model.configuration.identity.NewIdentityProviderEntity;
import io.gravitee.rest.api.model.configuration.identity.RoleMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.UpdateIdentityProviderEntity;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.identity.IdentityProviderActivationService;
import io.gravitee.rest.api.service.configuration.identity.IdentityProviderService;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.AbstractService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.expression.ParseException;
import org.springframework.stereotype.Component;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class IdentityProviderServiceImpl extends AbstractService implements IdentityProviderService {

    private static final String CLIENT_ID = "clientId";
    // A user's source is its identity provider's id: these would make an identity provider's users pass for built-in ones.
    private static final Set<String> BUILT_IN_SOURCES = Set.of(
        IdpSource.GRAVITEE.value(),
        IdpSource.MEMORY.value(),
        IdpSource.CLOUD_TOKEN.value()
    );

    @Lazy
    @Autowired
    private IdentityProviderRepository identityProviderRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private IdentityProviderActivationService identityProviderActivationService;

    @Override
    public IdentityProviderEntity create(ExecutionContext executionContext, NewIdentityProviderEntity newIdentityProviderEntity) {
        try {
            log.debug("Create identity provider {}", newIdentityProviderEntity);

            String id = IdGenerator.generate(newIdentityProviderEntity.getName());
            if (BUILT_IN_SOURCES.contains(id) || identityProviderRepository.findById(id).isPresent()) {
                throw new IdentityProviderAlreadyExistsException(newIdentityProviderEntity.getName());
            }

            validatePersistedClaimsWhitelist(newIdentityProviderEntity.getPersistedClaimsWhitelist());

            IdentityProvider identityProvider = convert(newIdentityProviderEntity);
            identityProvider.setOrganizationId(executionContext.getOrganizationId());

            // If provider is a social type, we must ensure required parameters
            if (identityProvider.getType() == IdentityProviderType.GOOGLE || identityProvider.getType() == IdentityProviderType.GITHUB) {
                checkSocialProvider(identityProvider);
            }

            // Set date fields
            identityProvider.setCreatedAt(new Date());
            identityProvider.setUpdatedAt(identityProvider.getCreatedAt());

            IdentityProvider createdIdentityProvider = identityProviderRepository.create(identityProvider);

            identityProviderActivationService.activateIdpOnTargets(
                executionContext,
                createdIdentityProvider.getId(),
                new IdentityProviderActivationService.ActivationTarget(
                    executionContext.getOrganizationId(),
                    IdentityProviderActivationReferenceType.ORGANIZATION
                )
            );

            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(singletonMap(IDENTITY_PROVIDER, createdIdentityProvider.getId()))
                    .event(IDENTITY_PROVIDER_CREATED)
                    .createdAt(createdIdentityProvider.getUpdatedAt())
                    .oldValue(null)
                    .newValue(forAudit(createdIdentityProvider))
                    .build()
            );

            return convert(createdIdentityProvider);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to create " + newIdentityProviderEntity, ex);
        }
    }

    @Override
    public IdentityProviderEntity update(
        ExecutionContext executionContext,
        String id,
        UpdateIdentityProviderEntity updateIdentityProvider
    ) {
        try {
            log.debug("Update identity provider {}", updateIdentityProvider);

            IdentityProvider identityProviderToUpdate = identityProviderRepository
                .findById(id)
                .filter(idp -> idp.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()))
                .orElseThrow(() -> new IdentityProviderNotFoundException(updateIdentityProvider.getName()));

            validatePersistedClaimsWhitelist(updateIdentityProvider.getPersistedClaimsWhitelist());
            validateGroupMappingExpressions(updateIdentityProvider.getGroupMappings());

            //TODO: Find a way to validate group mapping conditions and role mapping expressions
            IdentityProvider identityProvider = convert(executionContext, updateIdentityProvider);

            identityProvider.setId(id);
            identityProvider.setType(identityProviderToUpdate.getType());
            identityProvider.setCreatedAt(identityProviderToUpdate.getCreatedAt());
            identityProvider.setUpdatedAt(new Date());
            identityProvider.setOrganizationId(identityProviderToUpdate.getOrganizationId());
            // Preserve the persisted claims whitelist when the update payload omits it (e.g. saved from a console
            // screen unaware of the field); clear it explicitly by sending an empty list.
            if (updateIdentityProvider.getPersistedClaimsWhitelist() == null) {
                identityProvider.setPersistedClaimsWhitelist(identityProviderToUpdate.getPersistedClaimsWhitelist());
            }
            identityProvider.setConfiguration(
                preserveClientSecret(identityProvider.getConfiguration(), identityProviderToUpdate.getConfiguration())
            );
            IdentityProvider updatedIdentityProvider = identityProviderRepository.update(identityProvider);

            // Audit
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(singletonMap(IDENTITY_PROVIDER, id))
                    .event(IDENTITY_PROVIDER_UPDATED)
                    .createdAt(identityProvider.getUpdatedAt())
                    .oldValue(forAudit(identityProviderToUpdate))
                    .newValue(forAudit(updatedIdentityProvider))
                    .build()
            );

            return convert(updatedIdentityProvider);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to update " + updateIdentityProvider, ex);
        }
    }

    @Override
    public IdentityProviderEntity findById(String id) {
        try {
            log.debug("Find identity provider by ID: {}", id);

            Optional<IdentityProvider> identityProvider = identityProviderRepository.findById(id);

            if (identityProvider.isPresent()) {
                return convert(identityProvider.get());
            }

            throw new IdentityProviderNotFoundException(id);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete an identity provider using its ID " + id, ex);
        }
    }

    @Override
    public void delete(ExecutionContext executionContext, String id) {
        try {
            log.debug("Delete identity provider: {}", id);

            IdentityProvider identityProvider = identityProviderRepository
                .findById(id)
                .filter(idp -> idp.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()))
                .orElseThrow(() -> new IdentityProviderNotFoundException(id));

            identityProviderRepository.delete(id);

            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(singletonMap(IDENTITY_PROVIDER, id))
                    .event(IDENTITY_PROVIDER_DELETED)
                    .createdAt(new Date())
                    .oldValue(forAudit(identityProvider))
                    .newValue(null)
                    .build()
            );

            identityProviderActivationService.deactivateIdpOnAllTargets(executionContext, id);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete an identity provider using its ID " + id, ex);
        }
    }

    private void checkSocialProvider(IdentityProvider identityProvider) {
        // For social provider, we need at least a clientId and a clientSecret
        Map<String, Object> providerConfiguration = identityProvider.getConfiguration();

        String clientId = (String) providerConfiguration.get(CLIENT_ID);
        if (clientId == null || clientId.isEmpty()) {
            throw new ClientIdRequiredException(identityProvider.getName());
        }

        String clientSecret = (String) providerConfiguration.get(CLIENT_SECRET);
        if (clientSecret == null || clientSecret.isEmpty()) {
            throw new ClientSecretRequiredException(identityProvider.getName());
        }
    }

    @Override
    public Set<IdentityProviderEntity> findAll(ExecutionContext executionContext) {
        try {
            return identityProviderRepository
                .findAllByOrganizationId(executionContext.getOrganizationId())
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to retrieve identity providers", ex);
        }
    }

    @Override
    public RoleMappingEntity getRoleMappings(String condition, Collection<String> inlineRoles) {
        RoleMappingEntity roleMapping = new RoleMappingEntity();
        roleMapping.setCondition(condition);
        if (inlineRoles != null) {
            List<String> organizationsRoles = new ArrayList<>();
            Map<String, List<String>> environmentsRoles = new HashMap<>();

            for (String role : inlineRoles) {
                String[] splitRole = role.split(":");
                if (splitRole[0].equals(io.gravitee.repository.management.model.RoleScope.ORGANIZATION.name())) {
                    organizationsRoles.add(splitRole[1]);
                } else if (splitRole[0].equals(io.gravitee.repository.management.model.RoleScope.ENVIRONMENT.name())) {
                    String environmentId;
                    String environmentRoleName;
                    if (splitRole.length == 2) {
                        // For compatibility. Old mapping style => ENVIRONMENT:ROLE_NAME
                        environmentId = GraviteeContext.getDefaultEnvironment();
                        environmentRoleName = splitRole[1];
                    } else {
                        // New mapping style => ENVIRONMENT:ENVIRONMENT_ID:ROLE_NAME
                        environmentId = splitRole[1];
                        environmentRoleName = splitRole[2];
                    }

                    List<String> environmentRoles = environmentsRoles.computeIfAbsent(environmentId, k -> new ArrayList<>());
                    environmentRoles.add(environmentRoleName);
                }
            }
            roleMapping.setOrganizations(organizationsRoles);
            roleMapping.setEnvironments(environmentsRoles);
        }

        return roleMapping;
    }

    /**
     * Validates the persisted claims whitelist: each entry must be a non-blank claim name (claim names are
     * provider-defined free-form strings, so only emptiness is checked — APIM-13950).
     */
    private void validatePersistedClaimsWhitelist(List<String> whitelist) {
        if (whitelist == null) {
            return;
        }
        for (String claimName : whitelist) {
            if (claimName == null || claimName.trim().isEmpty()) {
                throw new InvalidDataException("Persisted claims whitelist must not contain empty claim names");
            }
        }
    }

    /**
     * Rejects a group mapping expression that does not parse, which would otherwise only fail at login, silently.
     */
    private void validateGroupMappingExpressions(List<GroupMappingEntity> groupMappings) {
        if (groupMappings == null) {
            return;
        }
        SpelExpressionParser parser = new SpelExpressionParser();
        for (GroupMappingEntity groupMapping : groupMappings) {
            if (groupMapping.getGroups() == null) {
                continue;
            }
            for (String group : groupMapping.getGroups()) {
                if (GroupMappingEntity.isExpression(group)) {
                    // The Console and Gamma edit one expression per line: a line break would split it on the next save
                    if (group.lines().count() > 1) {
                        throw new InvalidDataException("Group mapping expression must fit on a single line: " + group);
                    }
                    try {
                        parser.parseExpression(group);
                    } catch (ParseException e) {
                        throw new InvalidDataException("Invalid group mapping expression: " + group, e);
                    }
                }
            }
        }
    }

    private IdentityProvider convert(NewIdentityProviderEntity newIdentityProviderEntity) {
        IdentityProvider identityProvider = new IdentityProvider();

        identityProvider.setId(IdGenerator.generate(newIdentityProviderEntity.getName()));
        identityProvider.setName(newIdentityProviderEntity.getName());
        identityProvider.setDescription(newIdentityProviderEntity.getDescription());
        identityProvider.setConfiguration(newIdentityProviderEntity.getConfiguration());
        identityProvider.setType(IdentityProviderType.valueOf(newIdentityProviderEntity.getType().name().toUpperCase()));
        identityProvider.setEnabled(newIdentityProviderEntity.isEnabled());
        identityProvider.setUserProfileMapping(newIdentityProviderEntity.getUserProfileMapping());
        identityProvider.setPersistedClaimsWhitelist(newIdentityProviderEntity.getPersistedClaimsWhitelist());
        identityProvider.setEmailRequired(newIdentityProviderEntity.isEmailRequired());
        identityProvider.setSyncMappings(newIdentityProviderEntity.isSyncMappings());

        return identityProvider;
    }

    private IdentityProviderEntity convert(IdentityProvider identityProvider) {
        IdentityProviderEntity identityProviderEntity = new IdentityProviderEntity();

        identityProviderEntity.setId(identityProvider.getId());
        identityProviderEntity.setName(identityProvider.getName());
        identityProviderEntity.setDescription(identityProvider.getDescription());
        identityProviderEntity.setEnabled(identityProvider.isEnabled());
        identityProviderEntity.setType(
            io.gravitee.rest.api.model.configuration.identity.IdentityProviderType.valueOf(identityProvider.getType().name().toUpperCase())
        );
        // In-process callers, including login, read clientSecret from this configuration.
        // Management API resources omit it before writing the HTTP response.
        identityProviderEntity.setConfiguration(identityProvider.getConfiguration());

        if (identityProvider.getGroupMappings() != null && !identityProvider.getGroupMappings().isEmpty()) {
            identityProviderEntity.setGroupMappings(
                identityProvider
                    .getGroupMappings()
                    .entrySet()
                    .stream()
                    .map(entry -> {
                        GroupMappingEntity groupMapping = new GroupMappingEntity();
                        groupMapping.setCondition(entry.getKey());
                        if (entry.getValue() != null) {
                            groupMapping.setGroups(Arrays.asList(entry.getValue()));
                        }
                        return groupMapping;
                    })
                    .collect(Collectors.toList())
            );
        }

        if (identityProvider.getRoleMappings() != null && !identityProvider.getRoleMappings().isEmpty()) {
            identityProviderEntity.setRoleMappings(
                identityProvider
                    .getRoleMappings()
                    .entrySet()
                    .stream()
                    .map(stringEntry -> this.getRoleMappings(stringEntry.getKey(), Arrays.asList(stringEntry.getValue())))
                    .collect(Collectors.toList())
            );
        }

        identityProviderEntity.setCreatedAt(identityProvider.getCreatedAt());
        identityProviderEntity.setUpdatedAt(identityProvider.getUpdatedAt());
        identityProviderEntity.setUserProfileMapping(identityProvider.getUserProfileMapping());
        identityProviderEntity.setPersistedClaimsWhitelist(identityProvider.getPersistedClaimsWhitelist());
        if (identityProvider.getEmailRequired() == null) {
            identityProviderEntity.setEmailRequired(true);
        } else {
            identityProviderEntity.setEmailRequired(identityProvider.getEmailRequired());
        }

        identityProviderEntity.setSyncMappings(identityProvider.getSyncMappings() != null && identityProvider.getSyncMappings());

        identityProviderEntity.setOrganization(identityProvider.getOrganizationId());
        return identityProviderEntity;
    }

    private IdentityProvider convert(ExecutionContext executionContext, UpdateIdentityProviderEntity updateIdentityProvider) {
        IdentityProvider identityProvider = new IdentityProvider();

        identityProvider.setName(updateIdentityProvider.getName());
        identityProvider.setDescription(updateIdentityProvider.getDescription());
        identityProvider.setEnabled(updateIdentityProvider.isEnabled());
        identityProvider.setConfiguration(updateIdentityProvider.getConfiguration());
        identityProvider.setUserProfileMapping(updateIdentityProvider.getUserProfileMapping());
        identityProvider.setPersistedClaimsWhitelist(updateIdentityProvider.getPersistedClaimsWhitelist());
        identityProvider.setEmailRequired(updateIdentityProvider.isEmailRequired());
        identityProvider.setSyncMappings(updateIdentityProvider.isSyncMappings());

        if (updateIdentityProvider.getGroupMappings() != null && !updateIdentityProvider.getGroupMappings().isEmpty()) {
            identityProvider.setGroupMappings(
                updateIdentityProvider
                    .getGroupMappings()
                    .stream()
                    .collect(
                        Collectors.toMap(GroupMappingEntity::getCondition, groupMappingEntity -> {
                            String[] groups = new String[groupMappingEntity.getGroups().size()];
                            return groupMappingEntity.getGroups().toArray(groups);
                        })
                    )
            );
        }

        if (updateIdentityProvider.getRoleMappings() != null && !updateIdentityProvider.getRoleMappings().isEmpty()) {
            identityProvider.setRoleMappings(
                updateIdentityProvider
                    .getRoleMappings()
                    .stream()
                    .collect(
                        Collectors.toMap(RoleMappingEntity::getCondition, roleMapping -> {
                            List<String> lstRoles = new ArrayList<>();
                            if (roleMapping.getOrganizations() != null && !roleMapping.getOrganizations().isEmpty()) {
                                roleMapping
                                    .getOrganizations()
                                    .forEach(organizationRoleName -> {
                                        // Ensure that the role is existing
                                        roleService.findByScopeAndName(
                                            RoleScope.ORGANIZATION,
                                            organizationRoleName,
                                            executionContext.getOrganizationId()
                                        );
                                        lstRoles.add(
                                            io.gravitee.repository.management.model.RoleScope.ORGANIZATION.name() +
                                                ":" +
                                                organizationRoleName
                                        );
                                    });
                            }
                            if (roleMapping.getEnvironments() != null && !roleMapping.getEnvironments().isEmpty()) {
                                roleMapping
                                    .getEnvironments()
                                    .forEach((environmentId, environmentRoles) -> {
                                        // Ensure that the role is existing
                                        environmentRoles.forEach(environmentRoleName -> {
                                            roleService.findByScopeAndName(
                                                RoleScope.ENVIRONMENT,
                                                environmentRoleName,
                                                executionContext.getOrganizationId()
                                            );
                                            lstRoles.add(
                                                io.gravitee.repository.management.model.RoleScope.ENVIRONMENT.name() +
                                                    ":" +
                                                    environmentId +
                                                    ":" +
                                                    environmentRoleName
                                            );
                                        });
                                    });
                            }

                            String[] roles = new String[lstRoles.size()];
                            return lstRoles.toArray(roles);
                        })
                    )
            );
        }

        return identityProvider;
    }

    /**
     * Audit serializes the provider it is given. The copy drops clientSecret so the persisted
     * provider, which login still reads, is not modified.
     */
    private static IdentityProvider forAudit(IdentityProvider source) {
        if (source == null) {
            return null;
        }
        IdentityProvider copy = new IdentityProvider();
        copy.setId(source.getId());
        copy.setOrganizationId(source.getOrganizationId());
        copy.setName(source.getName());
        copy.setDescription(source.getDescription());
        copy.setEnabled(source.isEnabled());
        copy.setType(source.getType());
        copy.setConfiguration(withoutClientSecret(source.getConfiguration()));
        copy.setGroupMappings(source.getGroupMappings());
        copy.setRoleMappings(source.getRoleMappings());
        copy.setUserProfileMapping(source.getUserProfileMapping());
        copy.setEmailRequired(source.getEmailRequired());
        copy.setSyncMappings(source.getSyncMappings());
        copy.setCreatedAt(source.getCreatedAt());
        copy.setUpdatedAt(source.getUpdatedAt());
        return copy;
    }

    /**
     * Keeps the stored client secret when an update omits it or sends a blank value. A null configuration
     * still clears the stored configuration.
     */
    private static Map<String, Object> preserveClientSecret(Map<String, Object> incoming, Map<String, Object> stored) {
        if (incoming == null) {
            return null;
        }
        Object incomingSecret = incoming.get(CLIENT_SECRET);
        if (incomingSecret instanceof String secret && !secret.isBlank()) {
            return incoming;
        }
        if (stored == null || !stored.containsKey(CLIENT_SECRET)) {
            return incoming;
        }
        Map<String, Object> merged = new HashMap<>(incoming);
        merged.put(CLIENT_SECRET, stored.get(CLIENT_SECRET));
        return merged;
    }
}
