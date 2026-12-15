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

import io.gravitee.gateway.handlers.api.ReactableApiProduct;
import io.gravitee.gateway.handlers.api.manager.ApiProductManager;
import io.gravitee.gateway.services.sync.process.common.model.SyncException;
import io.gravitee.gateway.services.sync.process.distributed.service.DistributedSyncService;
import io.gravitee.gateway.services.sync.process.repository.service.PlanService;
import io.gravitee.gateway.services.sync.process.repository.synchronizer.apiproduct.ApiProductReactorDeployable;
import io.reactivex.rxjava3.core.Completable;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author Arpit Mishra (arpit.mishra at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@RequiredArgsConstructor
public class ApiProductDeployer implements Deployer<ApiProductReactorDeployable> {

    private final ApiProductManager apiProductManager;
    private final PlanService planService;
    private final DistributedSyncService distributedSyncService;
    private final ApiProductSubscriptionRefresher subscriptionRefresher;

    @Override
    public Completable deploy(ApiProductReactorDeployable deployable) {
        ReactableApiProduct reactableApiProduct = deployable.reactableApiProduct();
        String apiProductId = deployable.apiProductId();

        log.debug("Deploying API Product [{}]", apiProductId);
        // Capture old product before register() replaces it (needed to compute removed APIs on update)
        ReactableApiProduct oldProduct = apiProductManager.get(apiProductId);
        Set<String> newApiIds = reactableApiProduct.getApiIds() != null ? reactableApiProduct.getApiIds() : Set.of();

        Completable doBeforeEmit = Completable.complete();
        if (oldProduct != null && oldProduct.getApiIds() != null && !oldProduct.getApiIds().isEmpty()) {
            Set<String> removedApiIds = oldProduct
                .getApiIds()
                .stream()
                .filter(id -> !newApiIds.contains(id))
                .collect(Collectors.toSet());
            if (!removedApiIds.isEmpty()) {
                doBeforeEmit = doBeforeEmit.andThen(
                    subscriptionRefresher.unregisterRemovedApis(
                        removedApiIds,
                        deployable.subscribablePlans(),
                        Set.of(reactableApiProduct.getEnvironmentId())
                    )
                );
            }
        }
        // The removed plans' subscriptions are cached on the APIs the product had, and on the ones it now has.
        Set<String> memberApiIds = new HashSet<>(newApiIds);
        if (oldProduct != null && oldProduct.getApiIds() != null) {
            memberApiIds.addAll(oldProduct.getApiIds());
        }
        // Deferred: the manager runs it only when it deploys or updates the product.
        doBeforeEmit = doBeforeEmit.andThen(
            Completable.defer(() -> {
                Set<String> previousPlans = planService.getSubscribablePlansForApiProduct(apiProductId);
                registerApiProductPlans(deployable);
                Completable load = newApiIds.isEmpty()
                    ? Completable.complete()
                    : subscriptionRefresher.refresh(deployable.subscribablePlans(), Set.of(reactableApiProduct.getEnvironmentId()));
                return load
                    .onErrorResumeNext(e -> {
                        // The member APIs keep serving the previous plans: keep them registered, so the next deployment
                        // evicts the plans this one removed.
                        planService.restore(deployable, previousPlans);
                        return Completable.error(e);
                    })
                    .andThen(Completable.defer(() -> unregisterRemovedPlans(deployable, previousPlans, memberApiIds)));
            })
        );

        return apiProductManager
            .register(reactableApiProduct, doBeforeEmit)
            .doOnComplete(() -> log.debug("API Product [{}] deployed successfully", apiProductId))
            .onErrorResumeNext(e ->
                Completable.error(
                    new SyncException(
                        String.format(
                            "An error occurred when trying to deploy API Product %s [%s].",
                            reactableApiProduct.getName(),
                            apiProductId
                        ),
                        e
                    )
                )
            );
    }

    private void registerApiProductPlans(ApiProductReactorDeployable deployable) {
        String apiProductId = deployable.apiProductId();
        planService.register(deployable);
        log.debug("Registered {} plans for API Product [{}]", deployable.subscribablePlans().size(), apiProductId);
    }

    /**
     * Evicts the subscriptions and API keys of the plans this deployment removed, once the subscriptions of the current
     * plans are loaded. The subscription sync does not process the closing of their subscriptions, as their plan is no
     * longer deployed, so nothing else evicts them before the API Product is undeployed.
     *
     * <p>Runs only after a successful load: a failed one stops the deployment before the product update is emitted, the
     * member APIs keep serving the previous plans, and those are registered again so the next deployment evicts them. The
     * refresher logs a failed eviction and goes on, so the deployment still completes and the member APIs get the new
     * plans.</p>
     */
    private Completable unregisterRemovedPlans(
        ApiProductReactorDeployable deployable,
        Set<String> previousPlans,
        Set<String> memberApiIds
    ) {
        Set<String> removedPlans = new HashSet<>(previousPlans);
        removedPlans.removeAll(deployable.subscribablePlans());
        if (removedPlans.isEmpty()) {
            return Completable.complete();
        }
        return subscriptionRefresher.unregisterRemovedPlans(memberApiIds, removedPlans);
    }

    private void unregisterApiProductPlans(ApiProductReactorDeployable deployable) {
        planService.unregister(deployable);
    }

    @Override
    public Completable doAfterDeployment(ApiProductReactorDeployable deployable) {
        return distributedSyncService.distributeIfNeeded(deployable);
    }

    @Override
    public Completable undeploy(ApiProductReactorDeployable deployable) {
        return Completable.fromRunnable(() -> {
            ReactableApiProduct reactableApiProduct = deployable.reactableApiProduct();
            String apiProductId = deployable.apiProductId();

            try {
                log.debug("Undeploying API Product [{}]", apiProductId);

                // Capture product and plans BEFORE unregister removes them (needed for subscription/API key cleanup)
                ReactableApiProduct currentProduct = apiProductManager.get(apiProductId);
                Set<String> subscribablePlans = planService.getSubscribablePlansForApiProduct(apiProductId);

                // Unregister subscriptions and API keys for all APIs in the product (must run before manager unregister)
                if (currentProduct != null && currentProduct.getApiIds() != null && !currentProduct.getApiIds().isEmpty()) {
                    subscriptionRefresher
                        .unregisterRemovedApis(currentProduct.getApiIds(), subscribablePlans, Set.of(currentProduct.getEnvironmentId()))
                        .blockingAwait();
                }

                apiProductManager.unregister(apiProductId);

                unregisterApiProductPlans(deployable);

                log.debug("API Product [{}] undeployed successfully", apiProductId);
            } catch (Exception e) {
                throw new SyncException(
                    String.format(
                        "An error occurred when trying to undeploy API Product %s [%s].",
                        reactableApiProduct != null ? reactableApiProduct.getName() : "unknown",
                        apiProductId
                    ),
                    e
                );
            }
        });
    }

    @Override
    public Completable doAfterUndeployment(ApiProductReactorDeployable deployable) {
        return distributedSyncService.distributeIfNeeded(deployable);
    }
}
