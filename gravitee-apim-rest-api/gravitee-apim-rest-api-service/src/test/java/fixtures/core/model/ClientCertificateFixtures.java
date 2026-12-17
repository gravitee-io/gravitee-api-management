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
package fixtures.core.model;

import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import java.util.Date;

public final class ClientCertificateFixtures {

    private ClientCertificateFixtures() {}

    public static ClientCertificate stored(
        String id,
        String applicationId,
        String name,
        Date endsAt,
        String pem,
        Date certificateExpiration,
        String environmentId,
        ClientCertificateStatus status
    ) {
        return new ClientCertificate(
            id,
            null,
            applicationId,
            name,
            null,
            endsAt,
            null,
            null,
            pem,
            certificateExpiration,
            null,
            null,
            null,
            environmentId,
            status
        );
    }
}
