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
package io.gravitee.rest.api.service.builder;

import io.gravitee.common.util.EnvironmentUtils;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Forward proxy read from the {@code httpClient.proxy} configuration: one proxy per target scheme, optional credentials,
 * and the hosts that bypass it ({@code exclude-hosts}, exact names or {@code *.domain} for its subdomains).
 */
public final class HttpProxySettings {

    public static final HttpProxySettings NONE = new HttpProxySettings(false, null, null, List.of());

    private static final String HTTP_SCHEME = "http";
    private static final String HTTPS_SCHEME = "https";
    private static final String WILDCARD_PREFIX = "*.";
    // The Management API HTTP clients have always defaulted to 3124 (gravitee.yml only shows 3128 as an example): changing it would
    // silently move deployments that leave the port out.
    private static final int DEFAULT_PROXY_PORT = 3124;

    private final boolean socks;
    private final ProxyEndpoint httpProxy;
    private final ProxyEndpoint httpsProxy;
    private final List<String> excludedHosts;

    private HttpProxySettings(boolean socks, ProxyEndpoint httpProxy, ProxyEndpoint httpsProxy, List<String> excludedHosts) {
        this.socks = socks;
        this.httpProxy = httpProxy;
        this.httpsProxy = httpsProxy;
        this.excludedHosts = excludedHosts;
    }

    public static HttpProxySettings from(ConfigurableEnvironment environment) {
        ProxyEndpoint httpProxy = readProxy(environment, HTTP_SCHEME);
        ProxyEndpoint httpsProxy = readProxy(environment, HTTPS_SCHEME);
        if (httpProxy == null && httpsProxy == null) {
            return NONE;
        }

        List<String> excludedHosts = EnvironmentUtils.getPropertiesStartingWith(environment, "httpClient.proxy.exclude-hosts")
            .values()
            .stream()
            .map(excludedHost -> String.valueOf(excludedHost).toLowerCase(Locale.ROOT))
            .toList();
        boolean socks = environment.getProperty("httpClient.proxy.type", "HTTP").startsWith("SOCK");
        return new HttpProxySettings(socks, httpProxy, httpsProxy, excludedHosts);
    }

    public Optional<ProxyEndpoint> proxyFor(String scheme, String host) {
        if (isExcluded(host)) {
            return Optional.empty();
        }
        if (HTTPS_SCHEME.equalsIgnoreCase(scheme)) {
            return Optional.ofNullable(httpsProxy);
        }
        if (HTTP_SCHEME.equalsIgnoreCase(scheme)) {
            return Optional.ofNullable(httpProxy);
        }
        return Optional.empty();
    }

    public boolean isEnabled() {
        return httpProxy != null || httpsProxy != null;
    }

    public boolean isSocks() {
        return socks;
    }

    public List<ProxyEndpoint> proxies() {
        return Stream.of(httpProxy, httpsProxy).filter(Objects::nonNull).toList();
    }

    private boolean isExcluded(String host) {
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        return excludedHosts
            .stream()
            .anyMatch(excludedHost ->
                excludedHost.startsWith(WILDCARD_PREFIX)
                    ? normalizedHost.endsWith(excludedHost.substring(WILDCARD_PREFIX.length() - 1))
                    : normalizedHost.equals(excludedHost)
            );
    }

    private static ProxyEndpoint readProxy(ConfigurableEnvironment environment, String scheme) {
        String prefix = "httpClient.proxy." + scheme + ".";
        String host = environment.getProperty(prefix + "host");
        if (host == null) {
            return null;
        }
        return new ProxyEndpoint(
            host,
            environment.getProperty(prefix + "port", Integer.class, DEFAULT_PROXY_PORT),
            environment.getProperty(prefix + "username"),
            environment.getProperty(prefix + "password")
        );
    }

    public record ProxyEndpoint(String host, int port, String username, String password) {
        @Override
        public String toString() {
            return "ProxyEndpoint[host=" + host + ", port=" + port + ", username=" + username + "]";
        }
    }
}
