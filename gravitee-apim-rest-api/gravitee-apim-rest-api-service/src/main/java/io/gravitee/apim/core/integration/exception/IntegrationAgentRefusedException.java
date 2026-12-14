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
package io.gravitee.apim.core.integration.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

/**
 * The integration's agent may not be sent this command now: the integration is held, its agent was downgraded, or it is not
 * connected. Nothing was sent.
 */
public class IntegrationAgentRefusedException extends ValidationDomainException {

    public IntegrationAgentRefusedException(String integrationId, String reason) {
        super(reason, Map.of("integrationId", integrationId));
    }
}
