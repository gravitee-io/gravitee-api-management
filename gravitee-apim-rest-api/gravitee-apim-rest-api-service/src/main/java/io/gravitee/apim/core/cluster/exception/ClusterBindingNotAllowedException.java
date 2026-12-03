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
package io.gravitee.apim.core.cluster.exception;

import io.gravitee.apim.core.exception.NotAllowedDomainException;

/** Refuses a binding of an API, or of a virtual cluster, to a cluster the caller is not a member of. */
public class ClusterBindingNotAllowedException extends NotAllowedDomainException {

    public ClusterBindingNotAllowedException(String clusterName) {
        super(
            "You are not a member of the cluster [" +
                clusterName +
                "]: you cannot bind an API or a virtual cluster to it, or change its connection. Ask an owner of the cluster to add you as a member."
        );
    }
}
