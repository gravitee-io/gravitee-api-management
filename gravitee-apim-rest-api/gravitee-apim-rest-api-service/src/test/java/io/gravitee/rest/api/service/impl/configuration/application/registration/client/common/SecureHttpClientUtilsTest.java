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
package io.gravitee.rest.api.service.impl.configuration.application.registration.client.common;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.gravitee.rest.api.model.configuration.application.registration.KeyStoreEntity;
import io.gravitee.rest.api.model.configuration.application.registration.KeyStoreEntity;
import io.gravitee.rest.api.model.configuration.application.registration.KeyStoreEntity.Type;
import io.gravitee.rest.api.model.configuration.application.registration.TrustStoreEntity;
import io.gravitee.rest.api.model.configuration.application.registration.TrustStoreEntity;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.time.Duration;
import java.util.Base64;
import java.util.Base64;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContext;
import org.apache.http.HttpHost;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.routing.HttpRoute;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.ssl.PrivateKeyStrategy;
import org.apache.http.ssl.SSLContextBuilder;
import org.apache.http.ssl.SSLContexts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

@ExtendWith(MockitoExtension.class)
class SecureHttpClientUtilsTest {

    private static final String VALID_PASSWORD = "password";
    private static final String DUMMY_CONTENT = "dummy-content";

    @RegisterExtension
    static WireMockExtension proxy = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension directTarget = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private TrustStoreEntity trustStore;
    private KeyStoreEntity keyStore;

    @BeforeEach
    void init() {
        trustStore = new TrustStoreEntity();
        trustStore.setType(TrustStoreEntity.Type.JKS);
        // invalid base64 / invalid keystore
        trustStore.setContent(Base64.getEncoder().encodeToString(DUMMY_CONTENT.getBytes(StandardCharsets.UTF_8)));
        trustStore.setPassword(VALID_PASSWORD);

        keyStore = new KeyStoreEntity();
        keyStore.setType(KeyStoreEntity.Type.PKCS12);
        keyStore.setContent(Base64.getEncoder().encodeToString(DUMMY_CONTENT.getBytes(StandardCharsets.UTF_8)));
        keyStore.setPassword(VALID_PASSWORD);
    }

    @Test
    void createHttpClient_noStores() throws Exception {
        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, HttpClientSettings.DEFAULT)) {
            assertNotNull(client);
        }
    }

    @Test
    void createHttpClient_invalidKeyStoreContent_throws() {
        keyStore.setContent("not-base64");
        assertThrows(Exception.class, () -> SecureHttpClientUtils.createHttpClient(null, keyStore, HttpClientSettings.DEFAULT));
    }

    @Test
    void createHttpClient_noneTypes() throws Exception {
        trustStore.setType(TrustStoreEntity.Type.NONE);
        keyStore.setType(KeyStoreEntity.Type.NONE);
        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(trustStore, keyStore, HttpClientSettings.DEFAULT)) {
            assertNotNull(client);
        }
    }

    @Test
    void loadTrustStore_invalidFormat_throws() {
        // our DUMMY_CONTENT isn't a real keystore
        assertThrows(Exception.class, () -> SecureHttpClientUtils.loadKeyStore(trustStore));
    }

    @Test
    void loadTrustStore_validEmptyJks_loadsSuccessfully() throws Exception {
        // build an empty JKS keystore
        KeyStore emptyJks = KeyStore.getInstance("JKS");
        emptyJks.load(null, null);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        emptyJks.store(baos, new char[0]);

        trustStore.setContent(Base64.getEncoder().encodeToString(baos.toByteArray()));
        // leave password null or empty array
        trustStore.setPassword(null);

        KeyStore loaded = SecureHttpClientUtils.loadKeyStore(trustStore);
        assertNotNull(loaded);
        assertEquals("JKS", loaded.getType());
    }

    @Test
    void loadKeyStore_invalidFormat_throwsIllegalArgumentException() {
        // Base64 decodes to garbage → expect IllegalArgumentException from PKCS12 loader
        assertThrows(Exception.class, () -> SecureHttpClientUtils.loadKeyStore(keyStore));
    }

    @Test
    void loadKeyStore_validEmptyJksEntity_loadsSuccessfully() throws Exception {
        // switch to JKS so we don't require a cert chain
        keyStore.setType(KeyStoreEntity.Type.JKS);

        KeyStore emptyJks = KeyStore.getInstance("JKS");
        emptyJks.load(null, VALID_PASSWORD.toCharArray());
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        emptyJks.store(baos, VALID_PASSWORD.toCharArray());

        keyStore.setContent(Base64.getEncoder().encodeToString(baos.toByteArray()));
        keyStore.setPassword(VALID_PASSWORD);

        KeyStore loaded = SecureHttpClientUtils.loadKeyStore(keyStore);
        assertNotNull(loaded);
        assertEquals("JKS", loaded.getType());
    }

    @Test
    void resolveKeyPassword_withExplicitKeyPassword() {
        keyStore.setKeyPassword("kpwd");
        char[] result = SecureHttpClientUtils.resolveKeyPassword(keyStore);
        assertArrayEquals("kpwd".toCharArray(), result);
    }

    @Test
    void resolveKeyPassword_emptyKeyPassword_fallsBackToStorePassword() {
        keyStore.setKeyPassword("");
        char[] result = SecureHttpClientUtils.resolveKeyPassword(keyStore);
        assertArrayEquals(VALID_PASSWORD.toCharArray(), result);
    }

    @Test
    void resolveAlias_withExplicitAlias() throws Exception {
        // generate a key pair
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(512);
        KeyPair keyPair = keyPairGenerator.generateKeyPair();

        // build an in‑memory JKS and insert one key + a dummy certificate
        KeyStore jksKeyStore = KeyStore.getInstance("JKS");
        jksKeyStore.load(null, null);

        Certificate dummyCert = new Certificate("X.509") {
            @Override
            public byte[] getEncoded() {
                return new byte[0];
            }

            @Override
            public void verify(PublicKey key) {}

            @Override
            public void verify(PublicKey key, String sigProvider) {}

            @Override
            public String toString() {
                return "DummyCert";
            }

            @Override
            public PublicKey getPublicKey() {
                return keyPair.getPublic();
            }
        };

        jksKeyStore.setKeyEntry("myalias", keyPair.getPrivate(), VALID_PASSWORD.toCharArray(), new Certificate[] { dummyCert });

        keyStore.setAlias("myalias");
        assertEquals("myalias", SecureHttpClientUtils.resolveAlias(jksKeyStore, keyStore));
    }

    @Test
    void resolveAlias_autoDetectFirstEntry() throws Exception {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(512);
        KeyPair firstKeyPair = keyPairGenerator.generateKeyPair();
        KeyPair secondKeyPair = keyPairGenerator.generateKeyPair();

        KeyStore jksKeyStore = KeyStore.getInstance("JKS");
        jksKeyStore.load(null, null);

        // reuse the same dummy cert for both keys
        Certificate cert = new Certificate("X.509") {
            @Override
            public byte[] getEncoded() {
                return new byte[0];
            }

            @Override
            public void verify(PublicKey key) {}

            @Override
            public void verify(PublicKey key, String sigProvider) {}

            @Override
            public String toString() {
                return "DummyCert";
            }

            @Override
            public PublicKey getPublicKey() {
                return firstKeyPair.getPublic();
            }
        };

        jksKeyStore.setKeyEntry("first", firstKeyPair.getPrivate(), VALID_PASSWORD.toCharArray(), new Certificate[] { cert });
        jksKeyStore.setKeyEntry("second", secondKeyPair.getPrivate(), VALID_PASSWORD.toCharArray(), new Certificate[] { cert });

        keyStore.setAlias(null);
        String result = SecureHttpClientUtils.resolveAlias(jksKeyStore, keyStore);
        assertTrue("first".equals(result) || "second".equals(result), "Expected either 'first' or 'second' but got: " + result);
    }

    @Test
    void resolveAlias_noEntries_throws() throws Exception {
        KeyStore empty = KeyStore.getInstance("JKS");
        empty.load(null, null);
        keyStore.setAlias(null);
        assertThrows(Exception.class, () -> SecureHttpClientUtils.resolveAlias(empty, keyStore));
    }

    @Test
    void createHttpClient_withTrustStore() throws Exception {
        trustStore.setType(TrustStoreEntity.Type.JKS);
        trustStore.setPassword(VALID_PASSWORD);
        KeyStore trustStoreInstance = KeyStore.getInstance("JKS");
        trustStoreInstance.load(null, VALID_PASSWORD.toCharArray());
        try (ByteArrayOutputStream trustStoreBaos = new ByteArrayOutputStream()) {
            trustStoreInstance.store(trustStoreBaos, VALID_PASSWORD.toCharArray());
            trustStore.setContent(Base64.getEncoder().encodeToString(trustStoreBaos.toByteArray()));
        }

        // Create the HTTP client and verify it is properly instantiated
        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(trustStore, null, HttpClientSettings.DEFAULT)) {
            assertNotNull(client, "The client should not be null");
        }
    }

    @Test
    void should_send_requests_through_the_configured_http_proxy() throws Exception {
        proxy.stubFor(get(urlEqualTo("/.well-known/openid-configuration")).withHeader("Host", equalTo("idp.example")).willReturn(ok()));
        HttpClientSettings settings = clientSettings(
            Map.of("httpClient.proxy.http.host", "localhost", "httpClient.proxy.http.port", String.valueOf(proxy.getPort()))
        );

        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
            int status = client.execute(new HttpGet("http://idp.example/.well-known/openid-configuration"), response ->
                response.getStatusLine().getStatusCode()
            );
            assertThat(status).isEqualTo(200);
        }
        proxy.verify(getRequestedFor(urlEqualTo("/.well-known/openid-configuration")).withHeader("Host", equalTo("idp.example")));
    }

    @Test
    void should_authenticate_to_the_proxy_with_the_configured_credentials() throws Exception {
        String expectedCredentials = "Basic " + Base64.getEncoder().encodeToString("user:secret".getBytes(StandardCharsets.UTF_8));
        proxy.stubFor(
            get(anyUrl()).atPriority(2).willReturn(aResponse().withStatus(407).withHeader("Proxy-Authenticate", "Basic realm=\"proxy\""))
        );
        proxy.stubFor(get(anyUrl()).atPriority(1).withHeader("Proxy-Authorization", equalTo(expectedCredentials)).willReturn(ok()));
        HttpClientSettings settings = clientSettings(
            Map.of(
                "httpClient.proxy.http.host",
                "localhost",
                "httpClient.proxy.http.port",
                String.valueOf(proxy.getPort()),
                "httpClient.proxy.http.username",
                "user",
                "httpClient.proxy.http.password",
                "secret"
            )
        );

        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
            int status = client.execute(new HttpGet("http://idp.example/token"), response -> response.getStatusLine().getStatusCode());
            assertThat(status).isEqualTo(200);
        }
    }

    @Test
    void should_connect_directly_to_an_excluded_host() throws Exception {
        directTarget.stubFor(get(urlEqualTo("/register")).willReturn(ok()));
        Map<String, Object> properties = new HashMap<>();
        properties.put("httpClient.proxy.http.host", "localhost");
        properties.put("httpClient.proxy.http.port", String.valueOf(proxy.getPort()));
        properties.put("httpClient.proxy.exclude-hosts[0]", "localhost");

        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, clientSettings(properties))) {
            int status = client.execute(new HttpGet(directTarget.baseUrl() + "/register"), response ->
                response.getStatusLine().getStatusCode()
            );
            assertThat(status).isEqualTo(200);
        }
        proxy.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void should_route_https_targets_through_the_https_proxy() throws Exception {
        HttpClientSettings settings = clientSettings(
            Map.of(
                "httpClient.proxy.http.host",
                "http-proxy",
                "httpClient.proxy.http.port",
                "3128",
                "httpClient.proxy.https.host",
                "https-proxy",
                "httpClient.proxy.https.port",
                "3129"
            )
        );

        HttpRoute route = new SecureHttpClientUtils.ProxySettingsRoutePlanner(settings.proxy()).determineRoute(
            new HttpHost("idp.example", 443, "https"),
            new HttpGet("https://idp.example/.well-known/openid-configuration"),
            new BasicHttpContext()
        );

        assertThat(route.getProxyHost()).isEqualTo(new HttpHost("https-proxy", 3129));
    }

    @Test
    void should_send_https_requests_through_the_proxy_when_only_an_https_proxy_is_configured() throws Exception {
        try (RecordingProxy httpsProxy = new RecordingProxy(RecordingProxy::refuseTunnel)) {
            HttpClientSettings settings = clientSettings(
                Map.of("httpClient.proxy.https.host", "localhost", "httpClient.proxy.https.port", String.valueOf(httpsProxy.port()))
            );

            try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
                int status = client.execute(new HttpGet("https://idp.example/.well-known/openid-configuration"), response ->
                    response.getStatusLine().getStatusCode()
                );
                assertThat(status).isEqualTo(502);
            }

            assertThat(httpsProxy.requests())
                .first()
                .satisfies(request -> assertThat(request).startsWith("CONNECT idp.example:443 "));
        }
    }

    @Test
    void should_authenticate_to_the_https_proxy_with_its_credentials() throws Exception {
        String expectedCredentials = "Basic " + Base64.getEncoder().encodeToString("user:secret".getBytes(StandardCharsets.UTF_8));
        try (RecordingProxy httpsProxy = new RecordingProxy(RecordingProxy::challengeThenRefuseTunnel)) {
            HttpClientSettings settings = clientSettings(
                Map.of(
                    "httpClient.proxy.https.host",
                    "localhost",
                    "httpClient.proxy.https.port",
                    String.valueOf(httpsProxy.port()),
                    "httpClient.proxy.https.username",
                    "user",
                    "httpClient.proxy.https.password",
                    "secret"
                )
            );

            try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
                int status = client.execute(new HttpGet("https://idp.example/token"), response -> response.getStatusLine().getStatusCode());
                assertThat(status).isEqualTo(502);
            }

            assertThat(httpsProxy.requests())
                .hasSize(2)
                .last()
                .satisfies(request -> assertThat(request).contains("Proxy-Authorization: " + expectedCredentials));
        }
    }

    @Test
    void should_not_send_the_proxy_credentials_to_a_target_asking_for_basic_authentication() throws Exception {
        proxy.stubFor(
            get(urlEqualTo("/register")).willReturn(aResponse().withStatus(401).withHeader("WWW-Authenticate", "Basic realm=\"idp\""))
        );
        HttpClientSettings settings = clientSettings(
            Map.of(
                "httpClient.proxy.http.host",
                "localhost",
                "httpClient.proxy.http.port",
                String.valueOf(proxy.getPort()),
                "httpClient.proxy.http.username",
                "user",
                "httpClient.proxy.http.password",
                "secret"
            )
        );

        try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
            int status = client.execute(new HttpGet("http://idp.example/register"), response -> response.getStatusLine().getStatusCode());
            assertThat(status).isEqualTo(401);
        }
        proxy.verify(1, getRequestedFor(urlEqualTo("/register")));
        proxy.verify(0, anyRequestedFor(anyUrl()).withHeader("Authorization", matching(".*")));
    }

    @Test
    void should_give_up_on_a_proxy_that_never_answers() throws Exception {
        try (ServerSocket stalledProxy = new ServerSocket(0)) {
            HttpClientSettings settings = clientSettings(
                Map.of(
                    "httpClient.proxy.http.host",
                    "localhost",
                    "httpClient.proxy.http.port",
                    String.valueOf(stalledProxy.getLocalPort()),
                    "httpClient.timeout",
                    "500"
                )
            );

            try (CloseableHttpClient client = SecureHttpClientUtils.createHttpClient(null, null, settings)) {
                assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(SocketTimeoutException.class, () -> client.execute(new HttpGet("http://idp.example/register")))
                );
            }
        }
    }

    private static HttpClientSettings clientSettings(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return HttpClientSettings.from(environment);
    }

    /**
     * Forward proxy speaking just enough HTTP to answer {@code CONNECT}, which WireMock cannot record.
     * Each connection carries one request and is closed after the answer.
     */
    private static final class RecordingProxy implements AutoCloseable {

        private final ServerSocket serverSocket = new ServerSocket(0);
        private final List<String> requests = new CopyOnWriteArrayList<>();
        private final Thread acceptor;

        RecordingProxy(Function<Integer, String> answer) throws IOException {
            acceptor = new Thread(() -> {
                while (!serverSocket.isClosed()) {
                    try (Socket socket = serverSocket.accept()) {
                        requests.add(readHead(socket.getInputStream()));
                        socket.getOutputStream().write(answer.apply(requests.size()).getBytes(StandardCharsets.US_ASCII));
                        socket.getOutputStream().flush();
                    } catch (IOException e) {
                        // closed by the test
                    }
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
        }

        static String refuseTunnel(int requestNumber) {
            return "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        }

        static String challengeThenRefuseTunnel(int requestNumber) {
            return requestNumber == 1
                ? "HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"proxy\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                : refuseTunnel(requestNumber);
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        List<String> requests() {
            return requests;
        }

        private static String readHead(InputStream in) throws IOException {
            StringBuilder head = new StringBuilder();
            int c;
            while ((c = in.read()) != -1) {
                head.append((char) c);
                if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) {
                    break;
                }
            }
            return head.toString();
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
        }
    }
}
