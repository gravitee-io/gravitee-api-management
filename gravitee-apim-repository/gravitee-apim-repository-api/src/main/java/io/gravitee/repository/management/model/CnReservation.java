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
package io.gravitee.repository.management.model;

import java.util.Date;
import java.util.Locale;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A certificate CN reserved by one application in a provider organization. The storage holds at most one reservation
 * per organization and {@link #getCommonNameKey() CN key}, so two CNs that differ only by case collide.
 *
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
public class CnReservation {

    private String id;
    private String organizationId;
    private String commonName;
    private String applicationId;
    private String environmentId;

    /** The latest X.509 expiry of the holder's certificates with this CN, deleted ones included. */
    private Date latestCertificateExpiry;

    /** Whether the CN was sent to the provider; a reservation that was never sent belongs to a held approval. */
    private boolean sent;

    /** Until when an approval that sends this CN waits for the provider's answer; null when none is in flight. */
    private Date approvalInFlightUntil;

    private Date createdAt;
    private Date updatedAt;

    /** The CN as the storage compares it: lower case, so the uniqueness of the storage ignores case. */
    public String getCommonNameKey() {
        return keyOf(commonName);
    }

    public static String keyOf(String commonName) {
        return commonName == null ? null : commonName.toLowerCase(Locale.ROOT);
    }
}
