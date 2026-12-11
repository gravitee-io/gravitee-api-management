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

import static io.gravitee.common.http.HttpHeaders.PROXY_AUTHORIZATION;

import io.gravitee.rest.api.service.builder.HttpProxySettings.ProxyEndpoint;
import jakarta.ws.rs.client.ClientBuilder;
import java.io.IOException;
import java.net.*;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.glassfish.jersey.client.ClientConfig;
import org.glassfish.jersey.client.HttpUrlConnectorProvider;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;

/**
 * This is an helper class which can be used to get a pre-configured jaxrs {@link ClientBuilder}.
 * The produced builder will be pre-configured with the following:
 * <ul>
 *     <li>Proxy settings based on gravitee <code>httpClient.proxy</code> configuration</li>.
 *     <li>Appropriate connection and read timeouts</li>
 * </ul>
 *
 * Notes:
 * This builder is only here to avoid duplicating code and can be viewed as a first step before we can provide an homogeneous way
 * to instantiate web clients for all Gravitee's components.
 * Note also, the JerseyClient will most probably be removed in favor of Vertx WebClient.
 * See https://github.com/gravitee-io/issues/issues/4728 for more details.
 *
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
public class JerseyClientBuilder {

    /**
     * Prepare a {@link ClientBuilder} with proxy and timeout defined according to {@link Environment} configuration.
     *
     * @param environment the environment containing all the configuration.
     * @return a pre-configured {@link ClientBuilder} that can still be customized if needed.
     */
    public static ClientBuilder newBuilder(Environment environment) {
        final ClientBuilder builder = ClientBuilder.newBuilder();
        initHttpProxy(builder, environment);

        final int timeout = environment.getProperty("httpClient.timeout", Integer.class, 10000);
        builder.connectTimeout(timeout, TimeUnit.MILLISECONDS);
        builder.readTimeout(timeout, TimeUnit.MILLISECONDS);

        return builder;
    }

    private static void initHttpProxy(ClientBuilder builder, Environment environment) {
        final HttpProxySettings proxySettings = HttpProxySettings.from((ConfigurableEnvironment) environment);

        final ClientConfig clientConfig = new ClientConfig().connectorProvider(
            new HttpUrlConnectorProvider().connectionFactory(url -> {
                final Optional<ProxyEndpoint> proxy = proxySettings.proxyFor(url.getProtocol(), url.getHost());
                if (proxy.isEmpty()) {
                    return (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
                }
                return openThroughProxy(url, proxy.get(), proxySettings.isSocks());
            })
        );

        builder.withConfig(clientConfig);
    }

    private static HttpURLConnection openThroughProxy(URL url, ProxyEndpoint proxy, boolean socks) throws IOException {
        final Proxy.Type type = socks ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
        final HttpURLConnection uc = (HttpURLConnection) url.openConnection(
            new Proxy(type, new InetSocketAddress(proxy.host(), proxy.port()))
        );

        if (proxy.username() != null) {
            if (socks) {
                setSocksProxyAuthenticator(proxy);
            } else {
                final String credentials = proxy.username() + ':' + proxy.password();
                uc.setRequestProperty(PROXY_AUTHORIZATION, "Basic " + new String(Base64.getEncoder().encode(credentials.getBytes())));
            }
        }
        return uc;
    }

    private static void setSocksProxyAuthenticator(ProxyEndpoint proxy) {
        Authenticator.setDefault(
            new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(
                        proxy.username(),
                        proxy.password() != null ? proxy.password().toCharArray() : new char[0]
                    );
                }
            }
        );
    }
}
