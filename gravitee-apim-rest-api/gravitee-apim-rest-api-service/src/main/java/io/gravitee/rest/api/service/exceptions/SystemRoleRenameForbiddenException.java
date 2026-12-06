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
package io.gravitee.rest.api.service.exceptions;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.permissions.RoleScope;
import java.util.Map;

public class SystemRoleRenameForbiddenException extends AbstractManagementException {

    private final String scope;
    private final String name;

    public SystemRoleRenameForbiddenException(RoleScope scope, String name) {
        this.scope = scope.name();
        this.name = name;
    }

    @Override
    public String getMessage() {
        return "Role [" + scope + "," + name + "] cannot be renamed or moved to another scope because it is a System role.";
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.BAD_REQUEST_400;
    }

    @Override
    public String getTechnicalCode() {
        return "role.notRenamable";
    }

    @Override
    public Map<String, String> getParameters() {
        return Map.of("scope", scope, "name", name);
    }
}
