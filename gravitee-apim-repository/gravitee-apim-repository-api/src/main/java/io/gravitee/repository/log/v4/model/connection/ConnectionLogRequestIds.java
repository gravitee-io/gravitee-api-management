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
package io.gravitee.repository.log.v4.model.connection;

import java.util.List;

/**
 * The request ids of the newest connection logs a search selects.
 *
 * @param requestIds newest first, each once
 * @param complete whether they are every request the search selects; when not, they are the newest ones only and
 *     what is counted among them is a lower bound
 */
public record ConnectionLogRequestIds(List<String> requestIds, boolean complete) {
    public static final ConnectionLogRequestIds NONE = new ConnectionLogRequestIds(List.of(), true);

    public ConnectionLogRequestIds {
        requestIds = List.copyOf(requestIds);
    }
}
