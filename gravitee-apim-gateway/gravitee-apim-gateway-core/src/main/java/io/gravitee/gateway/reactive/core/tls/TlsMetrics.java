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

import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECKey;
import java.security.interfaces.EdECKey;
import java.security.interfaces.RSAKey;
import java.security.spec.NamedParameterSpec;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;

/**
 * Records the TLS facts of a connection as v4 additional metrics, so analytics can tell which clients and backends
 * already negotiate a post-quantum key exchange.
 * <p>
 * The key prefixes ({@code keyword_}, {@code bool_}) are what the Elasticsearch mapping and the analytics engine type
 * additional metrics by; the values are low-cardinality on purpose.
 */
public final class TlsMetrics {

    private static final String INBOUND = "tls_";
    private static final String ENDPOINT = "tls_endpoint_";

    enum PqcReadiness {
        READY("ready"),
        CAPABLE("capable"),
        NOT_READY("not-ready"),
        UNKNOWN("unknown");

        private final String value;

        PqcReadiness(String value) {
            this.value = value;
        }
    }

    private TlsMetrics() {}

    /**
     * Records the connection between a client and the gateway. The peer certificate, if any, is the mTLS client one.
     */
    public static void inbound(Metrics metrics, SSLSession session) {
        if (metrics == null || session == null) {
            return;
        }
        final Optional<TlsHandshakeInfo> info = TlsHandshakeInfo.from(session);
        record(metrics, INBOUND, "client-cert-", session, info, info.map(TlsMetrics::clientReadiness).orElse(PqcReadiness.UNKNOWN));
    }

    /**
     * Records the connection between the gateway and a backend: the gateway is the client, so what it offered is its
     * own configuration, and a backend can only be judged on a post-quantum offer.
     */
    public static void endpoint(Metrics metrics, SSLSession session) {
        if (metrics == null || session == null) {
            return;
        }
        final Optional<TlsHandshakeInfo> info = TlsHandshakeInfo.from(session);
        record(metrics, ENDPOINT, "cert-", session, info, info.map(TlsMetrics::backendReadiness).orElse(PqcReadiness.UNKNOWN));
        endpointHost(session).ifPresent(host -> putKeyword(metrics, ENDPOINT + "host", host));
    }

    /**
     * The host and port the gateway connected to, as it named them for SNI and hostname verification: one API can
     * proxy to several endpoints, each with its own TLS termination and certificate.
     */
    private static Optional<String> endpointHost(SSLSession session) {
        final String host = session.getPeerHost();
        if (host == null || host.isBlank()) {
            return Optional.empty();
        }
        final String name = host.trim().toLowerCase(Locale.ROOT);
        return Optional.of(session.getPeerPort() > 0 ? name + ":" + session.getPeerPort() : name);
    }

    private static void record(
        Metrics metrics,
        String prefix,
        String certificatePrefix,
        SSLSession session,
        Optional<TlsHandshakeInfo> info,
        PqcReadiness readiness
    ) {
        putKeyword(metrics, prefix + "protocol", session.getProtocol());
        putKeyword(metrics, prefix + "cipher", session.getCipherSuite());
        putKeyword(metrics, prefix + "pqc-readiness", readiness.value);
        info.ifPresent(handshake -> {
            putKeyword(metrics, prefix + "group", handshake.negotiatedGroup());
            metrics.putAdditionalMetric("bool_" + prefix + "offered-pqc", handshake.offeredPostQuantum());
        });
        peerCertificate(session).ifPresent(certificate -> {
            putKeyword(metrics, prefix + certificatePrefix + "key-alg", certificate.getPublicKey().getAlgorithm());
            putKeyword(metrics, prefix + certificatePrefix + "sig-alg", certificate.getSigAlgName());
            keySize(certificate.getPublicKey()).ifPresent(size -> putKeyword(metrics, prefix + certificatePrefix + "key-size", size));
            if (certificate.getNotAfter() != null) {
                putKeyword(metrics, prefix + certificatePrefix + "not-after", certificate.getNotAfter().toInstant().toString());
            }
            fingerprint(certificate).ifPresent(fingerprint -> putKeyword(metrics, prefix + certificatePrefix + "fingerprint", fingerprint));
        });
    }

    private static PqcReadiness clientReadiness(TlsHandshakeInfo info) {
        if (!info.offeredPostQuantum()) {
            return PqcReadiness.NOT_READY;
        }
        return info.negotiatedPostQuantum() ? PqcReadiness.READY : PqcReadiness.CAPABLE;
    }

    private static PqcReadiness backendReadiness(TlsHandshakeInfo info) {
        if (!info.offeredPostQuantum()) {
            return PqcReadiness.UNKNOWN;
        }
        return info.negotiatedPostQuantum() ? PqcReadiness.READY : PqcReadiness.NOT_READY;
    }

    /** The key size in bits, as a keyword: the RSA modulus, the EC field, the Edwards curve. Empty for any other key. */
    private static Optional<String> keySize(PublicKey key) {
        return switch (key) {
            case RSAKey rsa -> Optional.of(String.valueOf(rsa.getModulus().bitLength()));
            case ECKey ec -> Optional.of(String.valueOf(ec.getParams().getCurve().getField().getFieldSize()));
            case EdECKey edwards -> Optional.of(NamedParameterSpec.ED448.getName().equals(edwards.getParams().getName()) ? "448" : "255");
            default -> Optional.empty();
        };
    }

    /** The SHA-256 of the DER encoding: tells certificates apart without recording who they name. */
    private static Optional<String> fingerprint(X509Certificate certificate) {
        try {
            return Optional.of(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded())));
        } catch (CertificateEncodingException | NoSuchAlgorithmException unreadable) {
            // A certificate that cannot be encoded cannot be told apart: its other facts are still recorded.
            return Optional.empty();
        }
    }

    private static Optional<X509Certificate> peerCertificate(SSLSession session) {
        try {
            final Certificate[] chain = session.getPeerCertificates();
            return chain.length > 0 && chain[0] instanceof X509Certificate leaf ? Optional.of(leaf) : Optional.empty();
        } catch (SSLPeerUnverifiedException noCertificate) {
            // A client without mTLS presents no certificate: nothing to record.
            return Optional.empty();
        }
    }

    private static void putKeyword(Metrics metrics, String name, String value) {
        if (value != null) {
            metrics.putAdditionalKeywordMetric("keyword_" + name, value);
        }
    }
}
