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
package io.gravitee.apim.core.user.domain_service.halt;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.StopApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.membership.query_service.MembershipQueryService;
import io.gravitee.apim.core.membership.query_service.RoleQueryService;
import io.gravitee.apim.core.subscription.domain_service.PauseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.service.common.ReferenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Stops what a user built from serving traffic: the accepted subscriptions of the applications it owns are paused, and the
 * started APIs it owns are stopped. Resources owned through a group are left as they are.
 */
@DomainService
@RequiredArgsConstructor
@CustomLog
public class HaltUserResourcesDomainService {

    private final RoleQueryService roleQueryService;
    private final MembershipQueryService membershipQueryService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final PauseSubscriptionDomainService pauseSubscriptionDomainService;
    private final ApiCrudService apiCrudService;
    private final StopApiDomainService stopApiDomainService;

    /**
     * Halts every resource it can, carrying on past a failure, and reports each one it could not halt. A failure to list
     * the subscriptions or the APIs is reported without an id, and does not keep the other half from being halted. Each pause
     * and each stop has its own transaction, so that a failure neither undoes nor prevents the others.
     */
    public Result halt(String userId, AuditInfo auditInfo) {
        var failures = new ArrayList<Failure>();
        var pausedSubscriptionIds = pauseSubscriptions(userId, auditInfo, failures);
        var stoppedApiIds = stopApis(userId, auditInfo, failures);
        return new Result(pausedSubscriptionIds, stoppedApiIds, failures);
    }

    private List<String> pauseSubscriptions(String userId, AuditInfo auditInfo, List<Failure> failures) {
        List<SubscriptionEntity> subscriptions;
        try {
            var applicationIds = ownedReferenceIds(
                userId,
                Membership.ReferenceType.APPLICATION,
                roleQueryService.findApplicationRole(SystemRole.PRIMARY_OWNER.name(), organization(auditInfo))
            );
            subscriptions = subscriptionQueryService.findAcceptedByApplicationIds(applicationIds);
        } catch (RuntimeException e) {
            log.warn("Unable to list the subscriptions to pause of the suspended user [userId={}]", userId, e);
            failures.add(new Failure(ResourceType.SUBSCRIPTION, null, Failure.NOT_LISTED));
            return List.of();
        }

        var pausedSubscriptionIds = new ArrayList<String>();
        for (var subscription : subscriptions) {
            try {
                pauseSubscriptionDomainService.pause(subscription, auditInfo);
                pausedSubscriptionIds.add(subscription.getId());
            } catch (RuntimeException e) {
                log.warn(
                    "Unable to pause the subscription [subscriptionId={}] of the suspended user [userId={}]",
                    subscription.getId(),
                    userId,
                    e
                );
                failures.add(new Failure(ResourceType.SUBSCRIPTION, subscription.getId(), Failure.NOT_PAUSED));
            }
        }
        return pausedSubscriptionIds;
    }

    private List<String> stopApis(String userId, AuditInfo auditInfo, List<Failure> failures) {
        List<Api> apis;
        try {
            var apiIds = ownedReferenceIds(
                userId,
                Membership.ReferenceType.API,
                roleQueryService.findApiRole(SystemRole.PRIMARY_OWNER.name(), organization(auditInfo))
            );
            apis = apiCrudService.findByIds(List.copyOf(apiIds));
        } catch (RuntimeException e) {
            log.warn("Unable to list the APIs to stop of the suspended user [userId={}]", userId, e);
            failures.add(new Failure(ResourceType.API, null, Failure.NOT_LISTED));
            return List.of();
        }

        var stoppedApiIds = new ArrayList<String>();
        for (var api : apis) {
            if (api.getLifecycleState() != Api.LifecycleState.STARTED) {
                continue;
            }
            try {
                if (stopApiDomainService.stop(api, inEnvironment(auditInfo, api.getEnvironmentId()))) {
                    stoppedApiIds.add(api.getId());
                } else {
                    failures.add(new Failure(ResourceType.API, api.getId(), Failure.FED_BY_KUBERNETES));
                }
            } catch (RuntimeException e) {
                log.warn("Unable to stop the API [apiId={}] of the suspended user [userId={}]", api.getId(), userId, e);
                failures.add(new Failure(ResourceType.API, api.getId(), Failure.NOT_STOPPED));
            }
        }
        return stoppedApiIds;
    }

    private static ReferenceContext organization(AuditInfo auditInfo) {
        return ReferenceContext.builder().referenceType(ReferenceContext.Type.ORGANIZATION).referenceId(auditInfo.organizationId()).build();
    }

    private static AuditInfo inEnvironment(AuditInfo auditInfo, String environmentId) {
        return AuditInfo.builder().organizationId(auditInfo.organizationId()).environmentId(environmentId).actor(auditInfo.actor()).build();
    }

    private Set<String> ownedReferenceIds(String userId, Membership.ReferenceType referenceType, Optional<Role> primaryOwnerRole) {
        return primaryOwnerRole
            .map(role ->
                membershipQueryService
                    .findByMemberIdAndMemberTypeAndReferenceType(userId, Membership.Type.USER, referenceType)
                    .stream()
                    .filter(membership -> role.getId().equals(membership.getRoleId()))
                    .map(Membership::getReferenceId)
                    .collect(Collectors.toSet())
            )
            .orElse(Set.of());
    }

    public enum ResourceType {
        SUBSCRIPTION,
        API,
        TOKEN,
    }

    /**
     * @param id the resource that could not be halted, or {@code null} when the resources could not be listed
     * @param message a fixed reason, safe to show: the cause stays in the server log
     */
    public record Failure(ResourceType type, String id, String message) {
        public static final String NOT_LISTED = "Could not be listed";
        public static final String NOT_PAUSED = "Could not be paused";
        public static final String NOT_STOPPED = "Could not be stopped";
        public static final String FED_BY_KUBERNETES = "Deployed by Kubernetes, to stop there";
        public static final String NOT_REVOKED = "Could not be revoked";
    }

    public record Result(List<String> pausedSubscriptionIds, List<String> stoppedApiIds, List<Failure> failures) {}
}
