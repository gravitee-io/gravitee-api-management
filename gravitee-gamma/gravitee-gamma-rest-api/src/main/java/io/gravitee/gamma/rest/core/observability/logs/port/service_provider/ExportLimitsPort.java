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
package io.gravitee.gamma.rest.core.observability.logs.port.service_provider;

import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;

/**
 * The export limits of this installation: its settings and the result window of its logs store.
 *
 * @author GraviteeSource Team
 */
public interface ExportLimitsPort {
    ExportLimits exportLimits();
}
