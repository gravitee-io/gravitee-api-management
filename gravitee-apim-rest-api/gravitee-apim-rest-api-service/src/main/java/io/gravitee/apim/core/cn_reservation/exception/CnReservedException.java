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
package io.gravitee.apim.core.cn_reservation.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

/**
 * The CN is reserved by another application in the provider organization. The holder is named only when the caller
 * can see it.
 */
public class CnReservedException extends ValidationDomainException {

    public CnReservedException(String commonName, String visibleHolderName) {
        super(message(commonName, visibleHolderName), Map.of("commonName", commonName));
    }

    public static String message(String commonName, String visibleHolderName) {
        return String.format(
            "the CN '%s' is already used in this Solace organization%s; an environment admin can release it once its holder has no accepted or paused federated mTLS subscription with that CN there",
            commonName,
            visibleHolderName == null ? "" : " by application '" + visibleHolderName + "'"
        );
    }
}
