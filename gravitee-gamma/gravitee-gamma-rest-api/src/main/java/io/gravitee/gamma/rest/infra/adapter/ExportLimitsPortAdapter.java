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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ExportLimitsPort;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import lombok.CustomLog;

/**
 * The export settings of {@code gravitee.yml}, bounded by the result window the logs store reports.
 *
 * <p>The settings are checked when this adapter is built, so a non-positive one stops the startup. The result window
 * is read from the repository on the first export limits asked for: the analytics repository plugin is loaded after
 * this context starts. The limits are then kept, the window being an index setting read once by the repository too.
 *
 * @author GraviteeSource Team
 */
@CustomLog
public class ExportLimitsPortAdapter implements ExportLimitsPort {

    private final int maxRows;
    private final int maxPageSize;
    private final MetricsRepository metricsRepository;
    private volatile ExportLimits limits;

    public ExportLimitsPortAdapter(int maxRows, int maxPageSize, MetricsRepository metricsRepository) {
        ExportLimits.requireValidSettings(maxRows, maxPageSize);
        this.maxRows = maxRows;
        this.maxPageSize = maxPageSize;
        this.metricsRepository = metricsRepository;
    }

    @Override
    public ExportLimits exportLimits() {
        var resolved = limits;
        if (resolved == null) {
            synchronized (this) {
                resolved = limits;
                if (resolved == null) {
                    resolved = new ExportLimits(maxRows, maxPageSize, metricsRepository.maxResultWindow());
                    warnAboutUnreachableSettings(resolved);
                    limits = resolved;
                }
            }
        }
        return resolved;
    }

    private static void warnAboutUnreachableSettings(ExportLimits limits) {
        if (limits.maxRowsExceedsResultWindow()) {
            log.warn(
                "gamma.observability.export.max-rows ({}) is above the logs store result window ({}): an export holds at most {} rows",
                limits.maxRows(),
                limits.resultWindow(),
                limits.cap()
            );
        }
        if (limits.maxPageSizeExceedsCap()) {
            log.warn(
                "gamma.observability.export.page-size ({}) is above the {} rows an export holds: export pages read at most {} rows",
                limits.maxPageSize(),
                limits.cap(),
                limits.pageSize()
            );
        }
    }
}
