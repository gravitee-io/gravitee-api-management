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
import io.gravitee.rest.api.model.parameters.Key;
import java.util.OptionalLong;
import lombok.Getter;
import lombok.Setter;

/**
 * The live session settings of the installation. Filled by the configuration service with the effective value of the
 * SYSTEM setting {@code liveSessions.maxDuration}, and never saved: no field carries a {@code @ParameterKey}.
 * Also holds the rule that makes a configured value usable, shared with the start of a live session.
 *
 * @author GraviteeSource Team
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class LiveSessions {

    public static final long DEFAULT_MAX_DURATION = Long.parseLong(Key.LIVE_SESSIONS_MAX_DURATION.defaultValue());

    private Long maxDuration;

    /**
     * @param configured the configured value of {@code liveSessions.maxDuration}
     * @return the value, when it is a whole number of milliseconds above 0 once trimmed; empty otherwise
     */
    public static OptionalLong usableMaxDuration(String configured) {
        if (configured == null) {
            return OptionalLong.empty();
        }
        try {
            long maxDuration = Long.parseLong(configured.trim());
            return maxDuration > 0 ? OptionalLong.of(maxDuration) : OptionalLong.empty();
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }
}
