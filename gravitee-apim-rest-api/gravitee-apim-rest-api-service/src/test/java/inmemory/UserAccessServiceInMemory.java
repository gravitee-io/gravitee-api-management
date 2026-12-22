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

import io.gravitee.apim.core.user.service_provider.UserAccessService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class UserAccessServiceInMemory implements UserAccessService, InMemoryAlternative<UserAccessServiceInMemory.Invalidation> {

    private final List<Invalidation> storage = new ArrayList<>();

    @Override
    public void invalidate(String organizationId, String userId) {
        storage.add(new Invalidation(organizationId, userId));
    }

    @Override
    public void initWith(List<Invalidation> items) {
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<Invalidation> storage() {
        return Collections.unmodifiableList(storage);
    }

    public record Invalidation(String organizationId, String userId) {}
}
