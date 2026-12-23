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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
        void should_record_only_server_leaf_metadata_without_mtls() throws Exception {
            var session = session(CLASSIC, null);
            var server = certificate("SHA256withECDSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 1, 2, 3 });
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { server });

            TlsMetrics.inbound(metrics, session, true);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_server-cert-key-alg", "EC")
                .containsEntry("keyword_tls_server-cert-sig-alg", "SHA256withECDSA")
                .containsEntry("keyword_tls_server-cert-key-size", "256")
                .containsEntry("keyword_tls_server-cert-not-after", "2027-03-01T12:00:00Z")
                .containsEntry("keyword_tls_server-cert-fingerprint", "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81")
                .hasSize(9);
            assertThat(metrics.boolAdditionalMetrics()).containsOnlyKeys("bool_tls_offered-pqc");
        }

        @Test
        void should_omit_server_metadata_for_null_or_empty_local_chains() throws Exception {
            var session = session(CLASSIC, null);
            when(session.getLocalCertificates()).thenReturn(null, new Certificate[0]);

            TlsMetrics.inbound(metrics, session);
            TlsMetrics.inbound(metrics, session);

            assertThat(metrics.keywordAdditionalMetrics().keySet()).noneMatch(key -> key.startsWith("keyword_tls_server-cert-"));
            assertThat(metrics.boolAdditionalMetrics()).containsOnlyKeys("bool_tls_offered-pqc");
        }

        @Test
        void should_not_read_any_certificates_when_disabled() throws Exception {
            var session = session(HYBRID, null);
            var chain = new Certificate[] { certificate("RSA", "SHA256withRSA"), ca(ecKey("secp256r1")) };
            when(session.getLocalCertificates()).thenReturn(chain);

            TlsMetrics.inbound(metrics, session, false);
            TlsMetrics.endpoint(metrics, session, false, null);

            verify(session, never()).getLocalCertificates();
            verify(session, never()).getPeerCertificates();
            assertThat(metrics.keywordAdditionalMetrics().keySet()).noneMatch(key -> key.contains("cert-"));
            assertThat(metrics.boolAdditionalMetrics().keySet()).noneMatch(key -> key.contains("cert-"));
        }

        @Test
        void should_record_the_client_certificate_key_size_expiry_and_fingerprint_under_mtls() throws Exception {
            final X509Certificate certificate = certificate("SHA256withECDSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 1, 2, 3 });

            TlsMetrics.inbound(metrics, session(CLASSIC, certificate));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_client-cert-key-size", "256")
                .containsEntry("keyword_tls_client-cert-not-after", "2027-03-01T12:00:00Z")
                .containsEntry("keyword_tls_client-cert-fingerprint", "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81");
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

        @Test
        void should_record_plain_http_protocol_and_not_ready_readiness() {
            TlsMetrics.inboundPlainHttp(metrics);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "HTTP")
                .containsEntry("keyword_tls_pqc-readiness", "not-ready")
                .doesNotContainKeys("keyword_tls_cipher", "keyword_tls_group");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", false);
        }

        @Test
        void should_ignore_null_metrics_on_plain_http() {
            TlsMetrics.inboundPlainHttp(null);
        }

        @Test
        void should_record_plain_tcp_protocol_and_not_ready_readiness() {
            TlsMetrics.inboundPlainTcp(metrics);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TCP")
                .containsEntry("keyword_tls_pqc-readiness", "not-ready")
                .doesNotContainKeys("keyword_tls_cipher", "keyword_tls_group");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", false);
        }

        @Test
        void should_omit_client_certificate_metadata_when_disabled() throws Exception {
            final X509Certificate certificate = certificate("SHA256withECDSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 1, 2, 3 });

            TlsMetrics.inbound(metrics, session(HYBRID, certificate), false);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_pqc-readiness", "ready")
                .doesNotContainKeys(
                    "keyword_tls_client-cert-key-alg",
                    "keyword_tls_client-cert-sig-alg",
                    "keyword_tls_client-cert-key-size",
                    "keyword_tls_client-cert-not-after",
                    "keyword_tls_client-cert-fingerprint"
                );
        }
    }

    @Nested
    class CertificateChains {

        @Test
        void should_find_a_p256_ca_anywhere_on_all_three_sides() throws Exception {
            var leaf = certificate("SHA384withECDSA", ecKey("secp384r1"), NOT_AFTER, new byte[] { 1 });
            var p256 = ca(ecKey("secp256r1"));
            var edwards = ca(edKey());
            var session = session(CLASSIC, leaf);
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { leaf, edwards, p256 });
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { leaf, p256, edwards });

            TlsMetrics.inbound(metrics, session);
            TlsMetrics.endpoint(metrics, session);

            for (var prefix : List.of("tls_server-cert-", "tls_client-cert-", "tls_endpoint_cert-")) {
                assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_" + prefix + "key-size", "384");
                assertCa(prefix, true, "EC", "256");
            }
        }

        @Test
        void should_ignore_a_p256_leaf_and_select_the_smallest_remaining_ca_on_each_side() throws Exception {
            var leaf = certificate("SHA256withRSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 1 });
            var rsa = ca(rsaKey(2048));
            var ec = ca(ecKey("secp384r1"));
            var session = session(CLASSIC, leaf);
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { leaf, rsa });
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { leaf, rsa, ec });

            TlsMetrics.inbound(metrics, session);
            TlsMetrics.endpoint(metrics, session);

            assertCa("tls_server-cert-", false, "RSA", "2048");
            assertCa("tls_client-cert-", false, "EC", "384");
            assertCa("tls_endpoint_cert-", false, "EC", "384");
        }

        @Test
        void should_prioritize_weak_keys_without_losing_the_p256_flag() throws Exception {
            var leaf = certificate("RSA", "SHA256withRSA");
            var p256 = ca(ecKey("secp256r1"));
            var weakRsa = ca(rsaKey(1024));
            var parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp224r1"));
            var curve = parameters.getParameterSpec(ECParameterSpec.class);
            var weakEc = ca(KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(curve.getGenerator(), curve)));
            var session = session(CLASSIC, leaf);
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { leaf, p256, weakRsa });
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { leaf, weakEc, p256 });

            TlsMetrics.inbound(metrics, session);

            assertCa("tls_server-cert-", true, "RSA", "1024");
            assertCa("tls_client-cert-", true, "EC", "224");
        }

        @Test
        void should_name_the_edwards_ca_curve_and_omit_unknown_key_sizes() throws Exception {
            var leaf = certificate("RSA", "SHA256withRSA");
            var edwards = ca(edKey());
            var unknown = certificate("other", "other");
            var session = session(CLASSIC, leaf);
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { leaf, unknown, edwards });
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { leaf, unknown });

            TlsMetrics.inbound(metrics, session);

            assertCa("tls_server-cert-", false, "Ed25519", "255");
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_client-cert-ca-p256", false);
            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_client-cert-ca-key-alg", "other")
                .doesNotContainKey("keyword_tls_client-cert-ca-key-size");
        }

        @Test
        void should_not_classify_non_p256_256bit_curve_such_as_secp256k1_as_p256() throws Exception {
            var leaf = certificate("SHA256withECDSA", ecKey("secp384r1"), NOT_AFTER, new byte[] { 1 });
            var secp256k1Ca = ca(secp256k1Key());
            var session = session(CLASSIC, leaf);
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { leaf, secp256k1Ca });

            TlsMetrics.endpoint(metrics, session);

            assertCa("tls_endpoint_cert-", false, "EC", "256");
        }

        @Test
        void should_cache_certificate_metadata_across_requests_on_same_session_and_shared_cert() throws Exception {
            var leaf = certificate("SHA256withECDSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 9, 8, 7 });
            var session1 = statefulSession(CLASSIC, leaf);
            var session2 = statefulSession(CLASSIC, leaf);

            TlsMetrics.endpoint(Metrics.builder().build(), session1);
            TlsMetrics.endpoint(Metrics.builder().build(), session1);
            TlsMetrics.endpoint(Metrics.builder().build(), session2);

            verify(session1, times(1)).getPeerCertificates();
            verify(leaf, times(1)).getEncoded();
        }

        @Test
        void should_omit_ca_metadata_without_an_x509_issuer() throws Exception {
            var leaf = certificate("SHA256withECDSA", ecKey("secp256r1"), NOT_AFTER, new byte[] { 1 });
            var session = session(CLASSIC, leaf);
            when(session.getLocalCertificates()).thenReturn(new Certificate[] { leaf, mock(Certificate.class) });

            TlsMetrics.inbound(metrics, session);
            TlsMetrics.endpoint(metrics, session);

            assertThat(metrics.keywordAdditionalMetrics().keySet()).noneMatch(key -> key.contains("ca-key-"));
            assertThat(metrics.boolAdditionalMetrics().keySet()).noneMatch(key -> key.endsWith("ca-p256"));
        }

        private void assertCa(String prefix, boolean p256, String algorithm, String size) {
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_" + prefix + "ca-p256", p256);
            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_" + prefix + "ca-key-alg", algorithm)
                .containsEntry("keyword_" + prefix + "ca-key-size", size);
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
        void should_omit_backend_certificate_metadata_when_disabled() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID, certificate("RSA", "SHA256withRSA")), false, null);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_endpoint_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_endpoint_pqc-readiness", "ready")
                .doesNotContainKeys("keyword_tls_endpoint_cert-key-alg", "keyword_tls_endpoint_cert-sig-alg");
        }

        @Test
        void should_record_the_backend_certificate_key_size_expiry_and_fingerprint() throws Exception {
            final X509Certificate certificate = certificate("SHA256withRSA", rsaKey(2048), NOT_AFTER, new byte[] { 4, 5, 6 });

            TlsMetrics.endpoint(metrics, session(HYBRID, certificate));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_cert-key-size", "2048")
                .containsEntry("keyword_tls_endpoint_cert-not-after", "2027-03-01T12:00:00Z")
                .containsKey("keyword_tls_endpoint_cert-fingerprint");
        }

        @Test
        void should_record_the_curve_size_and_unified_name_of_an_edwards_key() throws Exception {
            final X509Certificate certificate = certificate("Ed25519", edKey(), NOT_AFTER, new byte[] { 7 });

            TlsMetrics.endpoint(metrics, session(HYBRID, certificate));

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_cert-key-alg", "Ed25519")
                .containsEntry("keyword_tls_endpoint_cert-key-size", "255");
        }

        @Test
        void should_leave_out_a_key_size_it_cannot_tell() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID, certificate("RSA", "SHA256withRSA")));

            assertThat(metrics.keywordAdditionalMetrics())
                .doesNotContainKey("keyword_tls_endpoint_cert-key-size")
                .containsEntry("keyword_tls_endpoint_cert-key-alg", "RSA");
        }

        @Test
        void should_flag_a_backend_that_picked_a_classic_group_despite_the_offer_as_not_ready() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID_OFFERED_CLASSIC_PICKED, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_pqc-readiness", "not-ready");
        }

        @Test
        void should_record_the_endpoint_host_and_port_it_connected_to() throws Exception {
            final SSLSession session = session(HYBRID, null);
            when(session.getPeerHost()).thenReturn("Orders.Internal");
            when(session.getPeerPort()).thenReturn(8443);

            TlsMetrics.endpoint(metrics, session);

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_host", "orders.internal:8443");
        }

        @Test
        void should_record_the_endpoint_host_alone_when_the_port_is_unknown() throws Exception {
            final SSLSession session = session(HYBRID, null);
            when(session.getPeerHost()).thenReturn("10.0.0.12");
            when(session.getPeerPort()).thenReturn(-1);

            TlsMetrics.endpoint(metrics, session);

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_host", "10.0.0.12");
        }

        @Test
        void should_record_no_endpoint_host_when_the_session_has_none() throws Exception {
            TlsMetrics.endpoint(metrics, session(HYBRID, null));

            assertThat(metrics.keywordAdditionalMetrics()).doesNotContainKey("keyword_tls_endpoint_host");
        }

        @Test
        void should_report_an_unknown_readiness_when_the_gateway_offered_no_hybrid() throws Exception {
            TlsMetrics.endpoint(metrics, session(CLASSIC, null));

            assertThat(metrics.keywordAdditionalMetrics()).containsEntry("keyword_tls_endpoint_pqc-readiness", "unknown");
        }

        @Test
        void should_fail_closed_when_context_has_no_policy_or_expired_policy() throws Exception {
            final HttpBaseExecutionContext ctx = mock(HttpBaseExecutionContext.class);
            when(ctx.metrics()).thenReturn(metrics);

            TlsMetrics.endpoint(ctx, session(HYBRID, null));
            assertThat(metrics.getAdditionalMetrics()).isNullOrEmpty();

            when(ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).thenReturn(
                new TlsCapturePolicy(true, true, true, Instant.now().minusSeconds(5))
            );
            TlsMetrics.endpoint(ctx, session(HYBRID, null));
            assertThat(metrics.getAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_resolve_live_registry_policy_and_use_fallback_host() throws Exception {
            final DefaultTlsCaptureRegistry registry = new DefaultTlsCaptureRegistry(Clock.systemUTC(), true, TlsCapturePolicy.DISABLED);
            registry.upsert("env-live", new TlsCapturePolicy(true, true, false, null));

            final HttpBaseExecutionContext ctx = mock(HttpBaseExecutionContext.class);
            when(ctx.metrics()).thenReturn(metrics);
            when(ctx.getComponent(TlsCaptureRegistry.class)).thenReturn(registry);
            when(ctx.getAttribute(ContextAttributes.ATTR_ENVIRONMENT)).thenReturn("env-live");

            TlsMetrics.endpoint(ctx, session(HYBRID, certificate("RSA", "SHA256withRSA")), "Backend.Example:8443");

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_endpoint_host", "backend.example:8443")
                .doesNotContainKey("keyword_tls_endpoint_cert-key-alg");

            // Administrative disablement immediately stops capture on the same context.
            registry.upsert("env-live", TlsCapturePolicy.DISABLED);
            final Metrics afterDisable = Metrics.builder().build();
            when(ctx.metrics()).thenReturn(afterDisable);
            TlsMetrics.endpoint(ctx, session(HYBRID, null), "backend.example:8443");
            assertThat(afterDisable.getAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_prefer_internal_attribute_registry_over_component_provider_on_hot_path() {
            final DefaultTlsCaptureRegistry registry = new DefaultTlsCaptureRegistry(Clock.systemUTC(), true, TlsCapturePolicy.DISABLED);
            final TlsCapturePolicy expected = new TlsCapturePolicy(true, false, true, null);
            registry.upsert("env-hot", expected);

            final HttpBaseExecutionContext ctx = mock(HttpBaseExecutionContext.class);
            when(ctx.getInternalAttributes()).thenReturn(
                Map.of(TlsCaptureRegistry.CONTEXT_ATTRIBUTE, registry, TlsCapturePolicy.ENVIRONMENT_ATTRIBUTE, "env-hot")
            );

            assertThat(TlsMetrics.resolvePolicy(ctx)).isEqualTo(expected);
            verify(ctx, never()).getComponent(any());
        }

        @Test
        void should_atomically_clear_stale_endpoint_metrics_across_hops_and_preserve_inbound() throws Exception {
            TlsMetrics.inbound(metrics, session(HYBRID, null));
            final SSLSession firstHop = session(HYBRID, certificate("RSA", "SHA256withRSA"));
            when(firstHop.getPeerHost()).thenReturn("hop1.example");
            when(firstHop.getPeerPort()).thenReturn(443);
            TlsMetrics.endpoint(metrics, firstHop);

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_endpoint_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_endpoint_cert-key-alg", "RSA");

            // Second hop is plain HTTP: all previous endpoint TLS keys (group, cipher, cert) must be cleared.
            TlsMetrics.endpointPlainHttp(metrics, "hop2.example:8080");

            assertThat(metrics.keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_endpoint_protocol", "HTTP")
                .containsEntry("keyword_tls_endpoint_pqc-readiness", "not-ready")
                .containsEntry("keyword_tls_endpoint_host", "hop2.example:8080")
                .doesNotContainKeys(
                    "keyword_tls_endpoint_cipher",
                    "keyword_tls_endpoint_group",
                    "keyword_tls_endpoint_cert-key-alg",
                    "keyword_tls_endpoint_cert-sig-alg"
                );
            assertThat(metrics.boolAdditionalMetrics()).containsEntry("bool_tls_endpoint_offered-pqc", false);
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

    private static SSLSession statefulSession(TlsHandshakeInfo info, X509Certificate peer) throws SSLPeerUnverifiedException {
        final Map<String, Object> values = new HashMap<>();
        values.put(TlsHandshakeInfo.SESSION_KEY, info);
        final SSLSession session = mock(SSLSession.class);
        when(session.getProtocol()).thenReturn("TLSv1.3");
        when(session.getCipherSuite()).thenReturn("TLS_AES_128_GCM_SHA256");
        when(session.getValue(anyString())).thenAnswer(inv -> values.get(inv.getArgument(0)));
        doAnswer(inv -> {
            values.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        })
            .when(session)
            .putValue(anyString(), any());
        if (peer != null) {
            when(session.getPeerCertificates()).thenReturn(new Certificate[] { peer });
        } else {
            when(session.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("no peer certificate"));
        }
        return session;
    }

    private static PublicKey secp256k1Key() {
        final BigInteger p = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16);
        final EllipticCurve curve = new EllipticCurve(new ECFieldFp(p), BigInteger.ZERO, BigInteger.valueOf(7));
        final ECPoint g = new ECPoint(
            new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
            new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
        );
        final BigInteger n = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
        final ECParameterSpec spec = new ECParameterSpec(curve, g, n, 1);
        final ECPublicKey key = mock(ECPublicKey.class);
        when(key.getAlgorithm()).thenReturn("EC");
        when(key.getParams()).thenReturn(spec);
        return key;
    }

    private static final Date NOT_AFTER = Date.from(Instant.parse("2027-03-01T12:00:00Z"));

    private static PublicKey rsaKey(int size) throws Exception {
        final KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(size);
        return generator.generateKeyPair().getPublic();
    }

    private static PublicKey ecKey(String curve) throws Exception {
        final KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return generator.generateKeyPair().getPublic();
    }

    private static PublicKey edKey() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPublic();
    }

    private static X509Certificate ca(PublicKey key) {
        var issuer = mock(X509Certificate.class);
        when(issuer.getPublicKey()).thenReturn(key);
        return issuer;
    }

    private static X509Certificate certificate(String signatureAlgorithm, PublicKey key, Date notAfter, byte[] encoded) throws Exception {
        final X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getPublicKey()).thenReturn(key);
        when(certificate.getSigAlgName()).thenReturn(signatureAlgorithm);
        when(certificate.getNotAfter()).thenReturn(notAfter);
        when(certificate.getEncoded()).thenReturn(encoded);
        return certificate;
    }

    private static X509Certificate certificate(String keyAlgorithm, String signatureAlgorithm) throws Exception {
        final PublicKey key = mock(PublicKey.class);
        when(key.getAlgorithm()).thenReturn(keyAlgorithm);
        final X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getPublicKey()).thenReturn(key);
        when(certificate.getSigAlgName()).thenReturn(signatureAlgorithm);
        when(certificate.getEncoded()).thenReturn(new byte[] { 0 });
        return certificate;
    }
}
