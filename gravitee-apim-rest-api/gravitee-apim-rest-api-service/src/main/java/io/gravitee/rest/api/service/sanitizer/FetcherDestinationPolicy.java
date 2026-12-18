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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.fetcher.api.DestinationForbiddenException;
import io.gravitee.fetcher.api.DestinationPolicy;
import io.gravitee.fetcher.api.FetcherConfiguration;
import io.gravitee.fetcher.api.FetcherException;
import io.gravitee.rest.api.fetcher.FetcherConfigurationAddress;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether a documentation fetcher may connect to the addresses its configuration names, following the
 * {@code imports} settings:
 * <ul>
 *     <li>every address field is checked, and so is any other value that is a URL, so that a field the regex does not
 *     know about is not left unchecked;</li>
 *     <li>only network locations are accepted: http, https, ssh and git URLs with a host, and the scp-like
 *     {@code [user@]host:path} form git uses for SSH. Local paths and other schemes are refused;</li>
 *     <li>when a whitelist is set, only the addresses it lists are accepted, whatever {@code allow-from-private} says;</li>
 *     <li>otherwise, unless private addresses are allowed, an address whose host resolves to a loopback, private,
 *     link-local, wildcard or multicast address is refused.</li>
 * </ul>
 */
public final class FetcherDestinationPolicy implements DestinationPolicy {

    private static final Set<String> NETWORK_SCHEMES = Set.of("http", "https", "ssh", "git");

    /**
     * The GitHub and Bitbucket fetchers put a repository name where the git fetcher puts an address. Only their
     * configurations carry one of these fields, so a bare name next to none of them is a git address: a local path.
     */
    private static final String REPOSITORY_FIELD = "repository";
    private static final Set<String> HOSTING_SERVICE_FIELDS = Set.of("githubUrl", "bitbucketUrl");
    private static final Pattern REPOSITORY_NAME = Pattern.compile("(?!\\.+$)[A-Za-z0-9._-]+");

    /** Relative scp-like address only: an absolute one cannot be told apart from {@code file:/path}. */
    private static final Pattern SCP_ADDRESS = Pattern.compile("(?:[^@/\\\\:\\s]+@)?([^@/\\\\:\\s]+):(?!/)\\S+");

    /** {@link URI#getHost()} is null for a host name that holds an underscore, which is common for internal services. */
    private static final Pattern REGISTRY_AUTHORITY = Pattern.compile("(?:[^@]*@)?([A-Za-z0-9._-]+)(?::\\d*)?");

    /** The link to the source shown to readers of the page: the fetcher never connects to it. */
    private static final String EDIT_LINK_FIELD = "editLink";

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final List<String> whitelist;
    private final boolean allowPrivate;
    private final HostResolver hostResolver;

    public FetcherDestinationPolicy(List<String> whitelist, boolean allowPrivate) {
        this(whitelist, allowPrivate, InetAddress::getAllByName);
    }

    FetcherDestinationPolicy(List<String> whitelist, boolean allowPrivate, HostResolver hostResolver) {
        this.whitelist = whitelist == null ? List.of() : whitelist;
        this.allowPrivate = allowPrivate;
        this.hostResolver = hostResolver;
    }

    public static FetcherDestinationPolicy of(ImportConfiguration importConfiguration) {
        return new FetcherDestinationPolicy(importConfiguration.getImportWhitelist(), importConfiguration.isAllowImportFromPrivate());
    }

    public void checkAllowed(FetcherConfiguration configuration) {
        checkAllowed(JSON_MAPPER.<JsonNode>valueToTree(configuration));
    }

    public void checkAllowed(JsonNode configuration) {
        if (configuration == null || !configuration.isObject()) {
            return;
        }
        Set<String> addressFields = FetcherConfigurationAddress.addressFields(configuration);
        for (var field : configuration.properties()) {
            if (!field.getValue().isTextual()) {
                continue;
            }
            var value = field.getValue().textValue();
            if (addressFields.contains(field.getKey())) {
                if (!value.isBlank() && !isRepositoryName(configuration, field.getKey(), value)) {
                    checkDestination(value);
                }
            } else if (!EDIT_LINK_FIELD.equals(field.getKey()) && UrlSanitizerUtils.isUrl(value)) {
                checkDestination(value);
            }
        }
    }

    private static boolean isRepositoryName(JsonNode configuration, String field, String value) {
        return (
            REPOSITORY_FIELD.equals(field) &&
            HOSTING_SERVICE_FIELDS.stream().anyMatch(configuration::has) &&
            REPOSITORY_NAME.matcher(value).matches()
        );
    }

    private void checkDestination(String address) {
        var host = checkedHost(address);
        if (mustRefusePrivateAddresses() && isPrivateHost(host)) {
            throw new UrlForbiddenException();
        }
    }

    /** The rules that need no name resolution: forbidden characters, network location and whitelist. */
    private String checkedHost(String address) {
        UrlSanitizerUtils.checkUrlForbiddenCharacters(address);
        var host = hostOf(address);
        if (!whitelist.isEmpty() && !UrlSanitizerUtils.isWhitelisted(address, whitelist)) {
            throw new UrlForbiddenException();
        }
        return host;
    }

    /** A whitelist, when set, replaces the private-address rule. */
    private boolean mustRefusePrivateAddresses() {
        return whitelist.isEmpty() && !allowPrivate;
    }

    /**
     * The host is resolved once and every address is checked; the one returned is the one the fetcher connects to.
     */
    @Override
    public InetAddress resolve(URI destination) throws FetcherException {
        final String host;
        try {
            host = checkedHost(destination.toString());
        } catch (UrlForbiddenException e) {
            throw forbidden();
        }
        final InetAddress[] addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new FetcherException("The host of the destination cannot be resolved", null);
        }
        if (mustRefusePrivateAddresses() && anyPrivate(addresses)) {
            throw forbidden();
        }
        return addresses[0];
    }

    /** The host is resolved only when the private-address rule applies. */
    @Override
    public void check(URI destination) throws FetcherException {
        try {
            checkDestination(destination.toString());
        } catch (UrlForbiddenException e) {
            throw forbidden();
        }
    }

    private static DestinationForbiddenException forbidden() {
        return new DestinationForbiddenException(new UrlForbiddenException().getMessage(), null);
    }

    private static String hostOf(String address) {
        if (!address.contains("://")) {
            Matcher scpAddress = SCP_ADDRESS.matcher(address);
            if (scpAddress.matches()) {
                return scpAddress.group(1);
            }
            throw new UrlForbiddenException();
        }
        URI uri;
        try {
            uri = new URI(address);
        } catch (URISyntaxException e) {
            throw new UrlForbiddenException();
        }
        var scheme = uri.getScheme();
        var host = uri.getHost() != null ? uri.getHost() : registryHost(uri.getRawAuthority());
        if (scheme == null || !NETWORK_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT)) || host == null || host.isBlank()) {
            throw new UrlForbiddenException();
        }
        return host;
    }

    private static String registryHost(String authority) {
        if (authority == null) {
            return null;
        }
        Matcher matcher = REGISTRY_AUTHORITY.matcher(authority);
        return matcher.matches() ? matcher.group(1) : null;
    }

    /**
     * Every address the host resolves to is checked, so that a name with one public and one private address is private.
     */
    private boolean isPrivateHost(String host) {
        try {
            return anyPrivate(hostResolver.resolve(host));
        } catch (UnknownHostException e) {
            // An address that cannot be resolved here cannot be shown to be public
            return true;
        }
    }

    private static boolean anyPrivate(InetAddress[] addresses) {
        for (InetAddress address : addresses) {
            if (UrlSanitizerUtils.isPrivate(address)) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }
}
