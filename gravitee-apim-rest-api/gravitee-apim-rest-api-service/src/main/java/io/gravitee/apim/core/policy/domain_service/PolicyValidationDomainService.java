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
package io.gravitee.apim.core.policy.domain_service;

import io.gravitee.apim.core.plugin.model.ApiProtocolType;
import io.gravitee.apim.core.plugin.model.FlowPhase;
import io.gravitee.apim.core.policy.exception.UnexpectedPoliciesException;
import io.gravitee.definition.model.v4.ApiType;
import java.util.List;

public interface PolicyValidationDomainService {
    String validateAndSanitizeConfiguration(String policyName, String configuration);

    void validatePoliciesFlowPhase(List<String> policyIds, ApiType apiType, FlowPhase phase) throws UnexpectedPoliciesException;

    /**
     * Refuses the installed policies not declaring the phase for the protocol; policies not installed are left out.
     */
    void validatePoliciesFlowPhase(List<String> policyIds, ApiProtocolType protocol, FlowPhase phase) throws UnexpectedPoliciesException;
}
