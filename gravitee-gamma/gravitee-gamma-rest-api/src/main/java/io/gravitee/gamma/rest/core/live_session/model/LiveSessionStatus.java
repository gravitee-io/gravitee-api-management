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
package io.gravitee.gamma.rest.core.live_session.model;

/** What a session is doing at an instant, read from its stop and its duration: never stored, as nothing writes at expiry. */
public enum LiveSessionStatus {
    /** Not stopped, and within its duration. */
    RUNNING,
    /** Stopped before its end, by a user or because its API was stopped. */
    STOPPED,
    /** Not stopped, and past its duration. */
    EXPIRED,
}
