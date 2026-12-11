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
package io.gravitee.rest.api.model.settings;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

/**
 * The live session settings of the installation. Filled by the configuration service with the effective value of the
 * SYSTEM setting {@code liveSessions.maxDuration}, and never saved: no field carries a {@code @ParameterKey}.
 *
 * @author GraviteeSource Team
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class LiveSessions {

    private Long maxDuration;
}
