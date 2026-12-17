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
package io.gravitee.apim.core.integration.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Keeps, per provider product, the plan setting the agent reported applying and its source. Nothing calls it yet: the caller
 * arrives with the handling of the agent's status report, which carries the settings.
 */
@UseCase
@RequiredArgsConstructor
public class RecordProductPlanSettingsUseCase {

    private final IntegrationCrudService integrationCrudService;

    public void execute(Input input) {
        integrationCrudService.updateAgentState(input.integrationId(), state -> state.withProductPlanSettings(input.settings()));
    }

    /**
     * @param settings the reported setting per provider product id: the id of the product in the provider (for Solace, the Event API
     *     Product id), the same key as the broker status, not the APIM API id. The agent sends it as API metadata at ingest. Null when
     *     the report carries no settings.
     */
    public record Input(String integrationId, Map<String, ProductPlanSetting> settings) {}
}
