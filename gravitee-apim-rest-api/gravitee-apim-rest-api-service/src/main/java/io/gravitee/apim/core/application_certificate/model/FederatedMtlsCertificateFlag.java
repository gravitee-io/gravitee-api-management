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
package io.gravitee.apim.core.application_certificate.model;

import java.util.Date;

/**
 * Why the certificates of an application with a federated mTLS subscription no longer work.
 *
 * @param brokerAcceptsUntil for {@link Type#NO_ACTIVE_CERTIFICATE_IN_GRAVITEE}, the latest X.509 expiry among the
 *     application's certificates: the broker only checks the CN and the X.509 validity, so it accepts them until then
 */
public record FederatedMtlsCertificateFlag(Type type, Date brokerAcceptsUntil) {
    public enum Type {
        /** No certificate of the application is within its X.509 validity: the broker refuses every one. */
        NO_VALID_CERTIFICATE,
        /** No certificate is active in Gravitee, but one is still within its X.509 validity. */
        NO_ACTIVE_CERTIFICATE_IN_GRAVITEE,
    }
}
