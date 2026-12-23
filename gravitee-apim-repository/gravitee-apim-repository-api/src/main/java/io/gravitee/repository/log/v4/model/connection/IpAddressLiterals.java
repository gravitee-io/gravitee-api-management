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
package io.gravitee.repository.log.v4.model.connection;

import com.google.common.net.InetAddresses;

/**
 * Shared rule for values that may be written onto an Elasticsearch {@code ip} field (for example
 * {@code remote-address}). Used by the gamma logs adapter, the connection metrics query adapter, and
 * filter-value listing so all three refuse the same inputs.
 */
public final class IpAddressLiterals {

    private IpAddressLiterals() {}

    /**
     * A full IPv4 or IPv6 address written as a literal, without any lookup. A scope id
     * ({@code fe80::1%en0}) is refused. Non-ASCII digits are refused: Guava accepts them, but the
     * Elasticsearch {@code ip} type does not store those forms.
     */
    public static boolean isLiteral(String typed) {
        if (typed == null || typed.indexOf('%') >= 0) {
            return false;
        }
        if (!typed.chars().allMatch(ch -> ch < 128)) {
            return false;
        }
        return InetAddresses.isInetAddress(typed);
    }
}
