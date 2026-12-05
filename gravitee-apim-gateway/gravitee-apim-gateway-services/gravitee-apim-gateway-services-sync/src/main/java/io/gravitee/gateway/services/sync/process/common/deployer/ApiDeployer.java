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
package io.gravitee.gateway.services.sync.process.common.deployer;

import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.services.SubscriptionCacheService;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.services.sync.process.common.model.SyncException;
import io.gravitee.gateway.services.sync.process.distributed.service.DistributedSyncService;
import io.gravitee.gateway.services.sync.process.repository.service.PlanService;
import io.gravitee.gateway.services.sync.process.repository.synchronizer.api.ApiReactorDeployable;
import io.reactivex.rxjava3.core.Completable;
import java.util.HashSet;
import java.util.Set;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
@CustomLog
public class ApiDeployer implements Deployer<ApiReactorDeployable> {

    private final ApiManager apiManager;
    private final PlanService planService;
    private final SubscriptionCacheService subscriptionService;
    private final DistributedSyncService distributedSyncService;

    @Override
    public Completable deploy(final ApiReactorDeployable deployable) {
        return registerApiOnReactor(deployable);
    }

    @Override
    public Completable doAfterDeployment(final ApiReactorDeployable deployable) {
        return Completable.fromRunnable(() -> {
            Set<String> previousPlans = planService.apiPlans(deployable.apiId());
            planService.register(deployable);
            unregisterSubscriptionsOfRemovedPlans(deployable, previousPlans);
        }).andThen(distributedSyncService.distributeIfNeeded(deployable));
    }

    /**
     * Evicts the subscriptions of the plans this deployment removed. The subscription sync does not process the
     * closing of their subscriptions, as their plan is no longer deployed, so nothing else evicts them before the API
     * is undeployed.
     */
    private void unregisterSubscriptionsOfRemovedPlans(final ApiReactorDeployable deployable, final Set<String> previousPlans) {
        if (previousPlans == null) {
            return;
        }
        Set<String> removedPlans = new HashSet<>(previousPlans);
        removedPlans.removeAll(deployable.subscribablePlans());
        if (removedPlans.isEmpty()) {
            return;
        }
        SyncIsolation.isolate(
            () -> "unregister subscriptions of plans %s removed from api [%s]".formatted(removedPlans, deployable.apiId()),
            () -> subscriptionService.unregisterByApiPlans(deployable.apiId(), removedPlans),
            t ->
                log.warn(
                    "An error occurred when trying to unregister subscriptions of plans {} removed from api [{}].",
                    removedPlans,
                    deployable.apiId(),
                    t
                )
        );
    }

    @Override
    public Completable undeploy(final ApiReactorDeployable deployable) {
        return unregisterApiFromReactor(deployable);
    }

    @Override
    public Completable doAfterUndeployment(final ApiReactorDeployable deployable) {
        return distributedSyncService.distributeIfNeeded(deployable);
    }

    private Completable registerApiOnReactor(final ApiReactorDeployable deployable) {
        return Completable.fromRunnable(() -> {
            ReactableApi<?> reactableApi = deployable.reactableApi();
            try {
                apiManager.register(reactableApi);
                log.debug("Api [{}] deployed ", deployable.apiId());
            } catch (Exception e) {
                throw new SyncException(
                    String.format("An error occurred when trying to deploy api %s [%s].", reactableApi.getName(), reactableApi.getId()),
                    e
                );
            }
        });
    }

    private Completable unregisterApiFromReactor(final ApiReactorDeployable deployable) {
        return Completable.fromRunnable(() -> {
            try {
                planService.unregister(deployable);
                apiManager.unregister(deployable.apiId());
                log.debug("Api [{}] undeployed ", deployable.apiId());
            } catch (Exception e) {
                throw new SyncException(String.format("An error occurred when trying to undeploy api [%s].", deployable.apiId()), e);
            }
        });
    }
}
