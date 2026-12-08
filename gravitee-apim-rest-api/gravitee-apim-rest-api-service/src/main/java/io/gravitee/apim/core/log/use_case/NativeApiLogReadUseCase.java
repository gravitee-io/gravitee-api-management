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
package io.gravitee.apim.core.log.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.log.crud_service.NativeApiLogCrudService;
import io.gravitee.apim.core.log.model.NativeApiLog;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Optional;

@UseCase
public class NativeApiLogReadUseCase {

    private final NativeApiLogCrudService nativeApiLogCrudService;
    private final EndUserDisplaySettingDomainService endUserDisplaySetting;

    public NativeApiLogReadUseCase(
        NativeApiLogCrudService nativeApiLogCrudService,
        EndUserDisplaySettingDomainService endUserDisplaySetting
    ) {
        this.nativeApiLogCrudService = nativeApiLogCrudService;
        this.endUserDisplaySetting = endUserDisplaySetting;
    }

    public record Input(ExecutionContext executionContext, String apiId, String requestId, Long from, Long to) {}

    public record Output(Optional<NativeApiLog> nativeApiLog) {}

    /** The Kafka principal names the caller like the end user of an HTTP call: it is served only where the organization displays the end user. */
    public Output execute(Input input) {
        return new Output(
            nativeApiLogCrudService
                .findLog(input.executionContext(), input.apiId(), input.requestId(), input.from(), input.to())
                .map(log -> withPrincipalShownTo(input.executionContext().getOrganizationId(), log))
        );
    }

    private NativeApiLog withPrincipalShownTo(String organizationId, NativeApiLog log) {
        if (log.getPrincipal() == null || endUserDisplaySetting.isDisplayed(organizationId)) {
            return log;
        }
        return log.toBuilder().principal(null).build();
    }
}
