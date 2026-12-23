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
        if (url == null || url.isBlank()) {
            throw new InvalidDataException("Url is invalid");
        }
        checkUrlForbiddenCharacters(url);
        checkUriSyntax(url);
        // A missing connection host is refused even when the URL is whitelisted or private destinations are allowed:
        // the Management API HTTP clients cannot connect to that host.
        if (connectionHost(url) == null) {
            throw new UrlForbiddenException();
        }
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

    static final HostResolver SYSTEM_RESOLVER = InetAddress::getAllByName;

    public static boolean isPrivate(String url) {
        return isPrivate(url, SYSTEM_RESOLVER);
    }

    static boolean isPrivate(String url, HostResolver hostResolver) {
        try {
            String host = connectionHost(url);
            if (host == null) {
                throw new InvalidDataException("Url [" + url + "] is invalid");
            }
            for (InetAddress address : hostResolver.resolve(host)) {
                if (isPrivate(address)) {
                    return true;
                }
            }
            return false;
        } catch (InvalidDataException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidDataException("Url [" + url + "] is invalid");
        }
    }

    /**
     * Host the Management API HTTP clients connect to. {@link URI#getHost()} is null when the authority is not a
     * server-based name, and those clients then fall back to their default host.
     */
    private static String connectionHost(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            return host;
        } catch (Exception e) {
            return null;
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
