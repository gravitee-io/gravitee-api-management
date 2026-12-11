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
package io.gravitee.apim.infra.deployment;

import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributions;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributor;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.plan.Plan;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Asks every {@link ApiDeploymentContributor} the context holds, in their order. It reads them through an
 * {@link ObjectProvider} on each call for the reason {@link CompositeApiDeploymentValidator} gives: a Gamma module
 * registers its contributor after the context is refreshed.
 *
 * <p>An API's plans are managed by one contributor at most: two answering for the same API is refused rather than
 * settled by their order. A contributor that fails, or answers {@code null}, fails the deployment with its name: falling
 * back to the stored plans would deploy plans its API was not meant to run.
 *
 * @author GraviteeSource Team
 */
@Service
public class CompositeApiDeploymentContributor implements ApiDeploymentContributions {

    private final ObjectProvider<ApiDeploymentContributor> contributors;

    public CompositeApiDeploymentContributor(ObjectProvider<ApiDeploymentContributor> contributors) {
        this.contributors = contributors;
    }

    @Override
    public Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition) {
        var answers = contributors
            .orderedStream()
            .map(contributor -> new Answer(contributor, plansOf(contributor, organizationId, environmentId, definition)))
            .filter(answer -> answer.plans().isPresent())
            .toList();
        if (answers.size() > 1) {
            throw new TechnicalDomainException(
                "The plans of the API %s are contributed by more than one module: %s".formatted(
                    definition.getId(),
                    answers
                        .stream()
                        .map(answer -> nameOf(answer.contributor()))
                        .toList()
                )
            );
        }
        return answers.stream().findFirst().flatMap(Answer::plans);
    }

    private static Optional<List<Plan>> plansOf(
        ApiDeploymentContributor contributor,
        String organizationId,
        String environmentId,
        Api definition
    ) {
        Optional<List<Plan>> plans;
        try {
            plans = contributor.plans(organizationId, environmentId, definition);
        } catch (RuntimeException e) {
            throw new TechnicalDomainException(
                "The contributor %s failed to give the plans of the API %s".formatted(nameOf(contributor), definition.getId()),
                e
            );
        }
        return Optional.ofNullable(plans).orElseThrow(() ->
            new TechnicalDomainException(
                "The contributor %s answered null for the API %s: it must answer empty when it does not manage the API's plans".formatted(
                    nameOf(contributor),
                    definition.getId()
                )
            )
        );
    }

    private static String nameOf(ApiDeploymentContributor contributor) {
        return contributor.getClass().getName();
    }

    private record Answer(ApiDeploymentContributor contributor, Optional<List<Plan>> plans) {}
}
