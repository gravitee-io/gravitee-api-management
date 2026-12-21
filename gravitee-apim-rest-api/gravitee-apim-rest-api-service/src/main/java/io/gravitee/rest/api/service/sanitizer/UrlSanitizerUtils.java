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
package io.gravitee.rest.api.service.sanitizer;

import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import lombok.CustomLog;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class UrlSanitizerUtils {

    public static boolean isUrl(String content) {
        if (content == null || content.isBlank()) {
            return false;
        }
        try {
            var uri = new URI(content);
            return uri.getScheme() != null && uri.getHost() != null;
        } catch (Exception e) {
            log.debug("Content is not a valid URL: {}", e.getMessage());
            return false;
        }
    }

    public static void checkAllowed(String url, List<String> whitelist, boolean allowPrivate) {
        checkUrlForbiddenCharacters(url);
        checkUriSyntax(url);
        if (whitelist != null && !whitelist.isEmpty()) {
            if (!isWhitelisted(url, whitelist)) {
                throw new UrlForbiddenException();
            }
        } else if (!allowPrivate && UrlSanitizerUtils.isPrivate(url)) {
            throw new UrlForbiddenException();
        }
    }

    public static boolean isWhitelisted(String url, List<String> whitelist) {
        return whitelist
            .stream()
            .anyMatch(whitelistUrl ->
                whitelistUrl.endsWith("/") ? url.startsWith(whitelistUrl) : (url.equals(whitelistUrl) || url.startsWith(whitelistUrl + '/'))
            );
    }

    public static boolean isPrivate(String url) {
        return isPrivate(url, InetAddress::getAllByName);
    }

    static boolean isPrivate(String url, HostResolver hostResolver) {
        try {
            for (InetAddress address : hostResolver.resolve(new URL(url).getHost())) {
                if (isPrivate(address)) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            throw new InvalidDataException("Url [" + url + "] is invalid");
        }
    }

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    static boolean isPrivate(InetAddress inetAddress) {
        return (
            inetAddress.isSiteLocalAddress() ||
            inetAddress.isAnyLocalAddress() ||
            inetAddress.isLoopbackAddress() ||
            inetAddress.isLinkLocalAddress() ||
            inetAddress.isMulticastAddress() ||
            isPrivateOwasp(inetAddress.getHostAddress())
        );
    }

    public static void checkUriSyntax(String url) {
        try {
            new URI(url);
        } catch (Exception e) {
            throw new UrlForbiddenException();
        }
    }

    /**
     * Check if url contains characters that may be used to enforce HTTP header injection attack
     */
    public static void checkUrlForbiddenCharacters(String url) {
        String urlEncodedCarriageReturn = "%0D";
        String urlEncodedLineFeed = "%0A";
        if (url.contains(urlEncodedCarriageReturn) || url.contains(urlEncodedLineFeed)) {
            throw new UrlForbiddenException();
        }
    }

    /**
     * Check ip address is private using owasp algorithm.
     */
    private static boolean isPrivateOwasp(String ipAddress) {
        List<String> ipPrefixes = new ArrayList<>();

        // Add prefix for loopback addresses.
        ipPrefixes.add("127.");
        ipPrefixes.add("0.");

        // Add IP V4 prefix for private addresses.
        // See https://en.wikipedia.org/wiki/Private_network
        ipPrefixes.add("10.");
        ipPrefixes.add("172.16.");
        ipPrefixes.add("172.17.");
        ipPrefixes.add("172.18.");
        ipPrefixes.add("172.19.");
        ipPrefixes.add("172.20.");
        ipPrefixes.add("172.21.");
        ipPrefixes.add("172.22.");
        ipPrefixes.add("172.23.");
        ipPrefixes.add("172.24.");
        ipPrefixes.add("172.25.");
        ipPrefixes.add("172.26.");
        ipPrefixes.add("172.27.");
        ipPrefixes.add("172.28.");
        ipPrefixes.add("172.29.");
        ipPrefixes.add("172.30.");
        ipPrefixes.add("172.31.");
        ipPrefixes.add("192.168.");
        ipPrefixes.add("169.254.");

        // Add IP V6 prefix for private addresses.
        // See https://en.wikipedia.org/wiki/Unique_local_address
        // See https://en.wikipedia.org/wiki/Private_network
        // See https://simpledns.com/private-ipv6
        ipPrefixes.add("fc");
        ipPrefixes.add("fd");
        ipPrefixes.add("fe");
        ipPrefixes.add("ff");
        ipPrefixes.add("::1");
        ipPrefixes.add("0:0:0:0:0:0:0:0");

        // Verify the provided IP address
        // Remove whitespace characters from the beginning/end of the string and convert it to lower case
        // Lower case is for preventing any IPV6 case bypass using mixed case depending on the source used to get the IP address

        String ipToVerify = ipAddress.toLowerCase();
        // Perform the check against the list of prefix

        for (String prefix : ipPrefixes) {
            if (ipToVerify.startsWith(prefix)) {
                return true;
            }
        }

        return false;
    }
}
