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
package io.gravitee.gamma.rest.core.live_session.exception;

import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionCallPosition;

/**
 * No call of the session at this position or with this id: an unknown call, a call of another session, a time and an id
 * that do not match, or a call whose traces are purged.
 */
public class LiveSessionCallNotFoundException extends NotFoundDomainException {

    public LiveSessionCallNotFoundException(LiveSessionCallPosition position) {
        this(position.toString());
    }

    /** @param call the id of the call, or its position */
    public LiveSessionCallNotFoundException(String call) {
        super("Live session call '" + call + "' not found", call);
    }
}
