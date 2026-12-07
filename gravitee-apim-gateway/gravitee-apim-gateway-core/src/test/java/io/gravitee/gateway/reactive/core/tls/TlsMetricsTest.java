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
package io.gravitee.gateway.reactive.core.tls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.List;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class TlsMetricsTest {

    private static final TlsHandshakeInfo HYBRID = new TlsHandshakeInfo(
        List.of("X25519MLKEM768", "x25519"),
        List.of("X25519MLKEM768"),
        "X25519MLKEM768",
        false,
        null
    );
    private static final TlsHandshakeInfo HYBRID_OFFERED_CLASSIC_PICKED = new TlsHandshakeInfo(
        List.of("X25519MLKEM768", "x25519"),
        List.of("X25519MLKEM768", "x25519"),
        "x25519",
        false,
        null
    );
    private static final TlsHandshakeInfo CLASSIC = new TlsHandshakeInfo(
        List.of("x25519", "secp256r1"),
        List.of("x25519"),
        "x25519",
        false,
        null
    );

    private final Metrics metrics = Metrics.builder().build();

    @Nested
    class Inbound {

        @Test
        void should_record_the_protocol_cipher_and_key_exchange_of_the_connection() throws Exception {
            TlsMetrics.inbound(metrics, session(HYBRID, null));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_cipher", "TLS_AES_128_GCM_SHA256")
                .containsEntry("keyword_tls_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_pqc-readiness", "ready");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", true);
        }

        @Test
        void should_flag_a_client_that_offered_a_hybrid_the_listener_did_not_pick_as_capable() throws Exception {
            TlsMetrics.inbound(metrics, session(HYBRID_OFFERED_CLASSIC_PICKED, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_pqc-readiness", "capable");
        }

        @Test
        void should_flag_a_client_that_offered_no_hybrid_as_not_ready() throws Exception {
            TlsMetrics.inbound(metrics, session(CLASSIC, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_pqc-readiness", "not-ready");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", false);
        }

        @Test
        void should_record_the_client_certificate_algorithms_under_mtls() throws Exception {
            TlsMetrics.inbound(metrics, session(CLASSIC, certificate("EC", "SHA256withECDSA")));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_client-cert-key-alg", "EC")
                .containsEntry("keyword_tls_client-cert-sig-alg", "SHA256withECDSA");
        }

        @Test
        void should_report_an_unknown_readiness_when_the_handshake_was_not_captured() throws Exception {
            TlsMetrics.inbound(metrics, session(null, null));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_pqc-readiness", "unknown")
                .doesNotContainKeys("keyword_tls_group", "keyword_tls_client-cert-key-alg");
            assertThat(metrics.boolAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_record_nothing_without_tls() {
            TlsMetrics.inbound(metrics, null);

            assertThat(metrics.getAdditionalMetrics()).isNullOrEmpty();
        }
    }

    @Nested
    class Endpoint {

        @Test
        void should_flag_a_backend_that_picked_the_hybrid_offered_as_ready() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID, certificate("RSA", "SHA256withRSA")));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_endpoint_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_endpoint_pqc-readiness", "ready")
                .containsEntry("keyword_tls_endpoint_cert-key-alg", "RSA")
                .containsEntry("keyword_tls_endpoint_cert-sig-alg", "SHA256withRSA");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_endpoint_offered-pqc", true);
        }

        @Test
        void should_flag_a_backend_that_picked_a_classic_group_despite_the_offer_as_not_ready() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID_OFFERED_CLASSIC_PICKED, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_pqc-readiness", "not-ready");
        }

        @Test
        void should_report_an_unknown_readiness_when_the_gateway_offered_no_hybrid() throws Exception {
            TlsMetrics.endpoint(metrics, session(CLASSIC, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_pqc-readiness", "unknown");
        }
    }

    private static SSLSession session(TlsHandshakeInfo info, X509Certificate peer) throws SSLPeerUnverifiedException {
        final SSLSession session = mock(SSLSession.class);
        when(session.getProtocol()).thenReturn("TLSv1.3");
        when(session.getCipherSuite()).thenReturn("TLS_AES_128_GCM_SHA256");
        when(session.getValue(TlsHandshakeInfo.SESSION_KEY)).thenReturn(info);
        if (peer != null) {
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { peer });
        } else {
            when(session.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("no peer certificate"));
        }
        return session;
    }

    private static X509Certificate certificate(String keyAlgorithm, String signatureAlgorithm) {
        final PublicKey key = mock(PublicKey.class);
        when(key.getAlgorithm()).thenReturn(keyAlgorithm);
        final X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getPublicKey()).thenReturn(key);
        when(certificate.getSigAlgName()).thenReturn(signatureAlgorithm);
        return certificate;
    }
}
