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
package io.gravitee.apim.core.cn_reservation.model;

import java.util.Date;
import java.util.Locale;
import lombok.Builder;

/**
 * A certificate CN reserved by one application in a provider organization (the integration's recorded organization).
 *
 * @param latestCertificateExpiry the latest X.509 expiry of the holder's certificates with this CN, deleted ones included
 * @param sent whether an approval sent the CN to the provider; a reservation never sent belongs to a held approval
 */
@Builder(toBuilder = true)
public record CnReservation(
    String id,
    String organizationId,
    String commonName,
    String applicationId,
    String environmentId,
    Date latestCertificateExpiry,
    boolean sent,
    Date createdAt,
    Date updatedAt,
    Date approvalInFlightUntil
) {
    /** Whether an approval that sends this CN still waits for the provider's answer. */
    public boolean approvalInFlight(Date now) {
        return approvalInFlightUntil != null && approvalInFlightUntil.after(now);
    }

    /** Two CNs collide when they are equal ignoring case. */
    public static boolean collide(String commonName, String otherCommonName) {
        return commonName != null && otherCommonName != null && key(commonName).equals(key(otherCommonName));
    }

    private static String key(String commonName) {
        return commonName.toLowerCase(Locale.ROOT);
    }
}
