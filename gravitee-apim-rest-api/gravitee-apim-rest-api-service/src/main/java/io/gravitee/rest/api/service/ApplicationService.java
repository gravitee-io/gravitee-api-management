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
package io.gravitee.rest.api.service;

import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.UpdateApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.application.ApplicationQuery;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.Sortable;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface ApplicationService {
    ApplicationEntity findById(final ExecutionContext executionContext, String applicationId);

    /**
     * The agent application acting for the given agent in this environment, when one does. One ever should:
     * creation and restoring refuse an application for an agent that already has one, which is what makes this a
     * lookup rather than a search — callers read the link from the agent's side without keeping a copy of it.
     * Those checks read before they write, so two concurrent creates can still both pass; the repository answers
     * with the oldest application, so a duplicate at least resolves the same way on every read.
     */
    Optional<ApplicationEntity> findByAgentEntityId(final ExecutionContext executionContext, String agentEntityId);

    Set<ApplicationListItem> findByIds(final ExecutionContext executionContext, Collection<String> applicationIds);

    Set<ApplicationListItem> findByIdsAndStatus(
        final ExecutionContext executionContext,
        Collection<String> applicationIds,
        ApplicationStatus applicationStatus
    );

    default Set<ApplicationListItem> findByUser(final ExecutionContext executionContext, String username) {
        return findByUser(executionContext, username, null);
    }

    Set<ApplicationListItem> findByUser(final ExecutionContext executionContext, String username, Sortable sortable);

    default Set<String> findIdsByUser(final ExecutionContext executionContext, String username) {
        return findIdsByUser(executionContext, username, null);
    }

    Set<String> findIdsByUser(final ExecutionContext executionContext, String username, Sortable sortable);

    Set<String> findIdsByUserAndPermission(
        ExecutionContext executionContext,
        String username,
        Sortable sortable,
        RolePermission rolePermission,
        RolePermissionAction... acl
    );

    Set<String> findIdsByOrganization(String organizationId);

    Set<String> findIdsByEnvironment(final ExecutionContext executionContext);

    Set<ApplicationListItem> findByGroups(ExecutionContext executionContext, List<String> groupId);

    Set<ApplicationListItem> findByGroupsAndStatus(ExecutionContext executionContext, List<String> groupId, String status);

    ApplicationEntity create(final ExecutionContext executionContext, NewApplicationEntity application, String username);

    ApplicationEntity update(final ExecutionContext executionContext, String applicationId, UpdateApplicationEntity application);

    void syncClientCertificates(ExecutionContext executionContext, String applicationId, UpdateApplicationEntity application);

    ApplicationEntity updateApiKeyMode(final ExecutionContext executionContext, String applicationId, ApiKeyMode apiKeyMode);

    ApplicationEntity renewClientSecret(final ExecutionContext executionContext, String applicationId);

    /**
     * Refuses an update that leaves the application without a client id while it holds subscriptions to JWT or OAuth2
     * plans, which the gateway matches on that very client id.
     *
     * @throws io.gravitee.rest.api.service.exceptions.ApplicationClientIdException when it holds such subscriptions
     */
    void refuseClientIdRemovalWithSubscriptions(ExecutionContext executionContext, String applicationId);

    ApplicationEntity restore(final ExecutionContext executionContext, String applicationId);

    default void archive(final ExecutionContext executionContext, String applicationId) {
        archive(executionContext, applicationId, false, false);
    }

    /**
     * @param closeInGraviteeOnly close in Gravitee only the federated subscriptions whose close the provider cannot confirm
     * @param acknowledged the caller acknowledges that the access of those subscriptions may remain in the provider
     * @return the Message VPNs where closing or releasing the federated mTLS subscriptions may delete the broker username
     */
    DeletionWarning archive(
        final ExecutionContext executionContext,
        String applicationId,
        boolean closeInGraviteeOnly,
        boolean acknowledged
    );

    InlinePictureEntity getPicture(final ExecutionContext executionContext, String apiId);

    InlinePictureEntity getBackground(final ExecutionContext executionContext, String application);

    Map<String, Object> findByIdAsMap(String id) throws TechnicalException;

    Page<ApplicationListItem> search(
        final ExecutionContext executionContext,
        ApplicationQuery applicationQuery,
        Sortable sortable,
        Pageable pageable
    );

    Set<String> searchIds(final ExecutionContext executionContext, ApplicationQuery applicationQuery, Sortable sortable);

    Set<String> findUserApplicationsIds(ExecutionContext executionContext, String username, ApplicationStatus status);
}
