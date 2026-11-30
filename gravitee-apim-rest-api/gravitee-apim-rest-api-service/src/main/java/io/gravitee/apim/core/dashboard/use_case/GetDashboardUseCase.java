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
package io.gravitee.apim.core.dashboard.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.dashboard.domain_service.DashboardDomainService;
import io.gravitee.apim.core.dashboard.exception.DashboardNotFoundException;
import io.gravitee.apim.core.dashboard.model.Dashboard;
import lombok.RequiredArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@UseCase
@RequiredArgsConstructor
public class GetDashboardUseCase {

    private final DashboardDomainService dashboardDomainService;
    private final EndUserDisplaySettingDomainService endUserDisplaySetting;

    public record Input(String organizationId, String environmentId, String dashboardId) {}

    public record Output(Dashboard dashboard) {}

    public Output execute(Input input) {
        var dashboard = dashboardDomainService
            .findByIdAndEnvironmentId(input.dashboardId(), input.environmentId())
            .orElseThrow(() -> new DashboardNotFoundException(input.dashboardId()));

        if (dashboard.holdsEndUserValues() && !endUserDisplaySetting.isDisplayed(input.organizationId())) {
            return new Output(dashboard.withoutEndUserValues());
        }
        return new Output(dashboard);
    }
}
