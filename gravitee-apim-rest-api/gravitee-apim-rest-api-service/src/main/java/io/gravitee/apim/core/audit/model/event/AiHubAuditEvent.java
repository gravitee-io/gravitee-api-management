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
package io.gravitee.apim.core.audit.model.event;

/**
 * Recorded against the environment, since an AI Hub belongs to exactly one. The entity affected is
 * named by the matching {@code AIHUB_*} audit property.
 */
public enum AiHubAuditEvent implements AuditEvent {
    AIHUB_API_KEY_CREATED,
    AIHUB_API_KEY_UPDATED,
    AIHUB_API_KEY_ROTATED,
    AIHUB_API_KEY_DELETED,
    AIHUB_PRINCIPAL_CREATED,
    AIHUB_PRINCIPAL_UPDATED,
    AIHUB_PRINCIPAL_DELETED,
    AIHUB_PRINCIPAL_ADMITTED,
    AIHUB_ACCESS_GROUP_CREATED,
    AIHUB_ACCESS_GROUP_UPDATED,
    AIHUB_ACCESS_GROUP_DELETED,
    AIHUB_TEAM_CREATED,
    AIHUB_TEAM_UPDATED,
    AIHUB_TEAM_DELETED,
    AIHUB_IDENTITY_PROVIDER_CREATED,
    AIHUB_IDENTITY_PROVIDER_UPDATED,
    AIHUB_IDENTITY_PROVIDER_DELETED,
    AIHUB_IDENTITY_MAPPING_RULES_UPDATED,
    AIHUB_BUDGET_PRESET_CREATED,
    AIHUB_BUDGET_PRESET_UPDATED,
    AIHUB_BUDGET_PRESET_DELETED,
    AIHUB_BUDGET_SET,
    AIHUB_BUDGET_REMOVED,
    AIHUB_BUDGET_RESET,
}
