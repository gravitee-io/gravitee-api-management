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
package io.gravitee.gamma.rest.resources.live_session.dto;

import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
import io.gravitee.gamma.rest.resources.RejectUnknownProperties;

/**
 * A new name for a live session.
 *
 * @param name required, which the use case checks after the permission
 */
@RejectUnknownProperties
public record UpdateLiveSessionRequestDto(String name) {
    public UpdateLiveSessionCommand toCommand() {
        return new UpdateLiveSessionCommand(name);
    }
}
