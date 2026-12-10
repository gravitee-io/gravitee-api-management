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
package io.gravitee.rest.api.model.kubernetes.v1alpha1;

import static org.apache.commons.lang3.StringUtils.*;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

/**
 * @author GraviteeSource Team
 */
@Builder
@Getter
@Setter
public class ApiExportQuery {

    private boolean removeIds;

    private String contextPath;

    private String version;

    private String contextRefName;

    private String contextRefNamespace;

    private String exclude;

    /**
     * Whether encrypted properties keep their ciphertext; only a caller who can update the API may receive it.
     */
    private boolean includeEncryptedValues;

    /**
     * Whether plans keep their security definition; only a caller who can read the API gateway definition and its plans may receive it.
     */
    private boolean includePlanSecurityConfiguration;

    public String[] getExcludedFields() {
        return exclude == null ? new String[] {} : exclude.split(",");
    }

    public boolean hasContextRef() {
        return isNotBlank(contextRefName);
    }

    public boolean hasVersion() {
        return isNotBlank(version);
    }

    public boolean hasContextPath() {
        return isNotBlank(contextPath);
    }
}
