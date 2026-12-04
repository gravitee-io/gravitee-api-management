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
package io.gravitee.apim.core.membership.model;

import java.time.ZonedDateTime;
import lombok.Builder;
import lombok.Data;

@Builder(toBuilder = true)
@Data
public class Role {

    private String id;
    private String name;
    private String referenceId;
    private ReferenceType referenceType;
    private Scope scope;
    private String description;
    private boolean defaultRole;
    private int[] permissions;
    private boolean system;
    private ZonedDateTime createdAt;
    private ZonedDateTime updatedAt;

    public enum ReferenceType {
        ENVIRONMENT,
        ORGANIZATION,
    }

    public enum Scope {
        API,
        APPLICATION,
        GROUP,
        ENVIRONMENT,
        ORGANIZATION,
        PLATFORM,
        INTEGRATION,
        CLUSTER,
        API_PRODUCT,
        AI_CATALOG,
        EXPLORER,
        AI_WORKSPACE,
        AI_HUB,
    }
}
