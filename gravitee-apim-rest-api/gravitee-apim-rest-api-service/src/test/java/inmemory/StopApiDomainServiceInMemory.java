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

import io.gravitee.apim.core.api.domain_service.StopApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class StopApiDomainServiceInMemory implements StopApiDomainService, InMemoryAlternative<String> {

    private final List<String> stoppedApiIds = new ArrayList<>();
    private final Map<String, AuditInfo> auditInfos = new HashMap<>();
    private final Set<String> failingApiIds = new HashSet<>();
    private final Set<String> fedByKubernetesApiIds = new HashSet<>();

    @Override
    public boolean stop(Api api, AuditInfo auditInfo) {
        if (failingApiIds.contains(api.getId())) {
            throw new IllegalStateException("internal detail that must not leak");
        }
        if (fedByKubernetesApiIds.contains(api.getId())) {
            return false;
        }
        stoppedApiIds.add(api.getId());
        auditInfos.put(api.getId(), auditInfo);
        return true;
    }

    public void failsFor(String apiId) {
        failingApiIds.add(apiId);
    }

    public void isFedByKubernetes(String apiId) {
        fedByKubernetesApiIds.add(apiId);
    }

    public AuditInfo auditInfoOf(String apiId) {
        return auditInfos.get(apiId);
    }

    @Override
    public void initWith(List<String> items) {
        stoppedApiIds.addAll(items);
    }

    @Override
    public void reset() {
        stoppedApiIds.clear();
        auditInfos.clear();
        failingApiIds.clear();
        fedByKubernetesApiIds.clear();
    }

    @Override
    public List<String> storage() {
        return Collections.unmodifiableList(stoppedApiIds);
    }
}
