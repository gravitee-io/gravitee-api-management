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
package io.gravitee.apim.core.utils;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class UrlOrigins {

    private static final Pattern PORT = Pattern.compile("\\d{1,5}");

    /** Compares scheme, host and effective port. A missing or unparsable URL is never the same origin. */
    public static boolean sameOrigin(@Nullable String reference, @Nullable String candidate) {
        if (reference == null || candidate == null) {
            return false;
        }
        try {
            URI stored = new URI(reference);
            URI other = new URI(candidate);
            if (stored.getScheme() == null || !stored.getScheme().equalsIgnoreCase(other.getScheme())) {
                return false;
            }
            HostAndPort storedHostAndPort = hostAndPort(stored);
            return storedHostAndPort != null && storedHostAndPort.equals(hostAndPort(other));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private record HostAndPort(String host, int port) {}

    private static @Nullable HostAndPort hostAndPort(URI uri) {
        String host = uri.getHost();
        int port = uri.getPort();
        if (host == null) {
            // URI gives no host for a name it rejects, such as a docker service name with an underscore.
            String authority = uri.getRawAuthority();
            if (authority == null) {
                return null;
            }
            int colon = authority.lastIndexOf(':');
            host = colon < 0 ? authority : authority.substring(0, colon);
            if (colon >= 0) {
                String rawPort = authority.substring(colon + 1);
                if (!PORT.matcher(rawPort).matches()) {
                    return null;
                }
                port = Integer.parseInt(rawPort);
            }
        }
        if (host.isEmpty()) {
            return null;
        }
        return new HostAndPort(host.toLowerCase(Locale.ROOT), effectivePort(uri.getScheme(), port));
    }

    private static int effectivePort(String scheme, int port) {
        if (port != -1) {
            return port;
        }
        return "https".equalsIgnoreCase(scheme) ? 443 : 80;
    }
}
