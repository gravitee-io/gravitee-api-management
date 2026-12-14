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
package fakes;

import io.gravitee.apim.core.plugin.model.ApiProtocolType;
import io.gravitee.apim.core.plugin.model.FlowPhase;
import io.gravitee.apim.core.plugin.model.PolicyPlugin;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.policy.exception.UnexpectedPoliciesException;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.util.List;

public class FakePolicyValidationDomainService implements PolicyValidationDomainService {

    public static final String SANITIZING_POLICY = "sanitize-config-policy";
    public static final String SANITIZED_CONFIGURATION = "{\"sanitized\":true}";

    @Override
    public String validateAndSanitizeConfiguration(String policyName, String configuration) {
        if (policyName.contains("throw_invalid_data_exception")) {
            throw new InvalidDataException("Invalid configuration for policy " + policyName);
        }
        if (SANITIZING_POLICY.equals(policyName)) {
            return SANITIZED_CONFIGURATION;
        }
        return configuration;
    }

    @Override
    public void validatePoliciesFlowPhase(List<String> policyIds, ApiType apiType, FlowPhase phase) throws UnexpectedPoliciesException {
        policyIds.forEach(policyId -> {
            if (policyId != null && policyId.contains("throw_unexpected_policy_exception")) {
                throw new UnexpectedPoliciesException(List.of(policyId), apiType.name(), phase.name());
            }
        });
    }

    @Override
    public void validatePoliciesFlowPhase(List<String> policyIds, ApiProtocolType protocol, FlowPhase phase)
        throws UnexpectedPoliciesException {
        policyIds.forEach(policyId -> {
            if (policyId != null && policyId.contains("throw_unexpected_policy_exception")) {
                throw UnexpectedPoliciesException.forProtocol(List.of(policyId), protocol.name(), phase.name());
            }
        });
    }
}
