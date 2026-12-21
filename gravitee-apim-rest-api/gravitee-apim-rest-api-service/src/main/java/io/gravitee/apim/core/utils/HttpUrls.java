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
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class HttpUrls {

    /** An absolute {@code http} or {@code https} URL carrying a host. A missing or unparsable URL is not one. */
    public static boolean isHttpUrl(@Nullable String url) {
        if (url == null) {
            return false;
        }
        try {
            var uri = new URI(url);
            var isHttpScheme = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return isHttpScheme && !host(uri.getRawAuthority()).isEmpty();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * The host part of an authority, dropping the user information before it and the port after it. Read from the raw
     * authority rather than {@code URI.getHost()}, which answers null for a name {@code java.net.URI} does not consider
     * registry-based, an internal host carrying an underscore for instance.
     */
    private static String host(@Nullable String authority) {
        if (authority == null) {
            return "";
        }
        var afterUserInfo = authority.substring(authority.lastIndexOf('@') + 1);
        var beforePort = afterUserInfo.startsWith("[")
            ? afterUserInfo.substring(0, afterUserInfo.indexOf(']') + 1)
            : afterUserInfo.split(":", 2)[0];
        return beforePort;
    }
}
