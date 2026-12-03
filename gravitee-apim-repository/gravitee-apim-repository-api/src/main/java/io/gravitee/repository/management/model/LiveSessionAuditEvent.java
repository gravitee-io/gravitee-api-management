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
package io.gravitee.repository.management.model;

/**
 * The live session events the audit filters list. Gamma writes them.
 *
 * @author GraviteeSource Team
 */
public enum LiveSessionAuditEvent implements Audit.ApiAuditEvent {
    LIVE_SESSION_CREATED,
    LIVE_SESSION_STOPPED,
    LIVE_SESSION_UPDATED,
    LIVE_SESSION_DELETED,
}
