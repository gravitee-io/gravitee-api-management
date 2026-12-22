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
package inmemory;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.user.service_provider.PersonalAccessTokenService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Stores the users whose tokens were revoked. */
public class PersonalAccessTokenServiceInMemory implements PersonalAccessTokenService, InMemoryAlternative<String> {

    private final List<String> storage = new ArrayList<>();
    private final Set<String> failingUserIds = new HashSet<>();

    @Override
    public void revokeAll(String userId, AuditInfo auditInfo) {
        if (failingUserIds.contains(userId)) {
            throw new IllegalStateException("internal detail that must not leak");
        }
        storage.add(userId);
    }

    public void failsFor(String userId) {
        failingUserIds.add(userId);
    }

    @Override
    public void initWith(List<String> items) {
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
        failingUserIds.clear();
    }

    @Override
    public List<String> storage() {
        return Collections.unmodifiableList(storage);
    }
}
