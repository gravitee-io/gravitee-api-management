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
package io.gravitee.apim.core.log.model;

import lombok.Builder;

/**
 * One decision of a kind on an api, by the id of its event. Built by name, so the ids cannot be swapped.
 *
 * @param phase the phase to read, such as {@code RESOLVED}; without one, the latest reported.
 */
@Builder
public record DecisionLogLookup(String decisionPointType, String apiId, String eventId, String phase) {}
