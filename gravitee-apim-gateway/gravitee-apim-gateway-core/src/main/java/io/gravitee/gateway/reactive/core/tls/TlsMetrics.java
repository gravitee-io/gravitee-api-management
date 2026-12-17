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

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.AdditionalMetric;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECKey;
import java.security.interfaces.EdECKey;
import java.security.interfaces.RSAKey;
import java.security.spec.ECFieldFp;
import java.security.spec.EllipticCurve;
import java.security.spec.NamedParameterSpec;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;

/**
 * Records the TLS facts of a connection as v4 additional metrics, so analytics can tell which clients and backends
 * already negotiate a post-quantum key exchange.
 * <p>
 * The key prefixes ({@code keyword_}, {@code bool_}) are what the Elasticsearch mapping and the analytics engine type
 * additional metrics by; the values are low-cardinality on purpose.
 * <p>
 * Note: Elasticsearch's {@code FilterAdapter} detects TLS telemetry queries by the {@code keyword_tls_} and
 * {@code bool_tls_} prefixes. If new numeric or other prefix families are added here, update
 * {@code FilterAdapter#TLS_ADDITIONAL_METRIC_PREFIXES} alongside them.
 */
public final class TlsMetrics {

    private static final String INBOUND = "tls_";
    private static final String ENDPOINT = "tls_endpoint_";
    private static final String KEYWORD_ENDPOINT_PREFIX = "keyword_" + ENDPOINT;
    private static final String BOOL_ENDPOINT_PREFIX = "bool_" + ENDPOINT;
    private static final String LOCAL_CERT_METADATA_KEY = "gravitee.tls.local-cert-metadata";
    private static final String PEER_CERT_METADATA_KEY = "gravitee.tls.peer-cert-metadata";

    /** NIST P-256 (secp256r1 / prime256v1) curve parameters from SEC 2 / FIPS 186-4. */
    private static final BigInteger P256_P = new BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16);
    private static final BigInteger P256_A = new BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFC", 16);
    private static final BigInteger P256_B = new BigInteger("5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B", 16);

    /**
     * Bounded identity-keyed cache for immutable leaf certificate facts (DER SHA-256 fingerprint, key, expiry)
     * so shared server/backend certificates are not re-encoded and re-hashed across new TLS sessions.
     */
    private static final Cache<X509Certificate, LeafCertMetadata> LEAF_METADATA_CACHE = CacheBuilder.newBuilder()
        .weakKeys()
        .maximumSize(512)
        .build();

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
     * Resolves the effective live {@link TlsCapturePolicy} for the given execution context.
     * Prefers the live {@link TlsCaptureRegistry} (so administrative disablement and snapshot expiration take effect
     * immediately on long-lived requests and subscriptions), falls back to {@link TlsCapturePolicy#CONTEXT_ATTRIBUTE}
     * with an expiration check, and fails closed to {@link TlsCapturePolicy#DISABLED} when absent.
     */
    public static TlsCapturePolicy resolvePolicy(BaseExecutionContext ctx) {
        if (ctx == null) {
            return TlsCapturePolicy.DISABLED;
        }
        TlsCaptureRegistry registry = safeGetComponent(ctx, TlsCaptureRegistry.class);
        Map<String, Object> internalAttributes = null;
        if (registry == null) {
            internalAttributes = safeGetInternalAttributes(ctx);
            if (
                internalAttributes != null && internalAttributes.get(TlsCaptureRegistry.CONTEXT_ATTRIBUTE) instanceof TlsCaptureRegistry r
            ) {
                registry = r;
            }
        }
        if (registry != null) {
            final TlsCapturePolicy live = registry.policyFor(resolveEnvironmentId(ctx, internalAttributes));
            return live != null ? live : TlsCapturePolicy.DISABLED;
        }
        final TlsCapturePolicy policy = ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE);
        return policy != null && policy.isActiveAt(Instant.now()) ? policy : TlsCapturePolicy.DISABLED;
    }

    /**
     * Records the connection between a client and the gateway. The peer certificate, if any, is the mTLS client one.
     */
    public static void inbound(Metrics metrics, SSLSession session) {
        inbound(metrics, session, true);
    }

    public static void inbound(Metrics metrics, SSLSession session, boolean includeCertificateMetadata) {
        if (metrics == null || session == null) {
            return;
        }
        final Optional<TlsHandshakeInfo> info = TlsHandshakeInfo.from(session);
        recordHandshake(metrics, INBOUND, session, info, info.map(TlsMetrics::clientReadiness).orElse(PqcReadiness.UNKNOWN));
        if (includeCertificateMetadata) {
            recordChain(metrics, INBOUND + "server-cert-", cachedChain(session, LOCAL_CERT_METADATA_KEY, session::getLocalCertificates));
            recordChain(metrics, INBOUND + "client-cert-", cachedChain(session, PEER_CERT_METADATA_KEY, () -> peerCertificates(session)));
        }
    }

    /**
     * Records an unencrypted plain HTTP connection between a client and the gateway so cryptography inventories
     * surface plain HTTP consumers alongside TLS ones.
     */
    public static void inboundPlainHttp(Metrics metrics) {
        inboundPlainProtocol(metrics, "HTTP");
    }

    /**
     * Records an unencrypted plain TCP connection between a client and the gateway so cryptography inventories
     * distinguish plaintext TCP traffic from plain HTTP and TLS.
     */
    public static void inboundPlainTcp(Metrics metrics) {
        inboundPlainProtocol(metrics, "TCP");
    }

    private static void inboundPlainProtocol(Metrics metrics, String protocol) {
        if (metrics == null) {
            return;
        }
        putKeyword(metrics, INBOUND + "protocol", protocol);
        putKeyword(metrics, INBOUND + "pqc-readiness", PqcReadiness.NOT_READY.value);
        metrics.putAdditionalMetric("bool_" + INBOUND + "offered-pqc", false);
    }

    /**
     * Records endpoint TLS telemetry on {@code ctx.metrics()} after checking the live capture policy (failing closed
     * when no active policy is present).
     */
    public static void endpoint(HttpBaseExecutionContext ctx, SSLSession session) {
        endpoint(ctx, session, null);
    }

    /**
     * Records endpoint TLS telemetry on {@code ctx.metrics()} with an optional fallback host when the session does
     * not carry a peer host, checking the live capture policy (failing closed when absent).
     */
    public static void endpoint(HttpBaseExecutionContext ctx, SSLSession session, String fallbackHost) {
        if (ctx == null || session == null) {
            return;
        }
        endpoint(ctx, ctx.metrics(), session, fallbackHost);
    }

    /**
     * Records endpoint TLS telemetry on an explicit {@link Metrics} instance after resolving the live capture policy
     * from {@code ctx} (failing closed when absent).
     */
    public static void endpoint(BaseExecutionContext ctx, Metrics metrics, SSLSession session) {
        endpoint(ctx, metrics, session, null);
    }

    public static void endpoint(BaseExecutionContext ctx, Metrics metrics, SSLSession session, String fallbackHost) {
        if (ctx == null || metrics == null || session == null) {
            return;
        }
        final TlsCapturePolicy policy = resolvePolicy(ctx);
        if (!policy.enabled()) {
            return;
        }
        endpoint(metrics, session, policy.includeCertificateMetadata(), fallbackHost);
    }

    /**
     * Records the connection between the gateway and a backend: the gateway is the client, so what it offered is its
     * own configuration, and a backend can only be judged on a post-quantum offer.
     */
    public static void endpoint(Metrics metrics, SSLSession session) {
        endpoint(metrics, session, true, null);
    }

    public static void endpoint(Metrics metrics, SSLSession session, boolean includeCertificateMetadata) {
        endpoint(metrics, session, includeCertificateMetadata, null);
    }

    public static void endpoint(Metrics metrics, SSLSession session, boolean includeCertificateMetadata, String fallbackHost) {
        if (metrics == null || session == null) {
            return;
        }
        clearEndpoint(metrics);
        final Optional<TlsHandshakeInfo> info = TlsHandshakeInfo.from(session);
        recordHandshake(metrics, ENDPOINT, session, info, info.map(TlsMetrics::backendReadiness).orElse(PqcReadiness.UNKNOWN));
        if (includeCertificateMetadata) {
            recordChain(metrics, ENDPOINT + "cert-", cachedChain(session, PEER_CERT_METADATA_KEY, () -> peerCertificates(session)));
        }
        endpointHost(session)
            .or(() -> normalizeHost(fallbackHost))
            .ifPresent(host -> putKeyword(metrics, ENDPOINT + "host", host));
    }

    /**
     * Records an unencrypted plain HTTP outbound endpoint connection on {@code ctx.metrics()} after checking the live
     * capture policy (failing closed when absent or when plain HTTP capture is disabled).
     */
    public static void endpointPlainHttp(HttpBaseExecutionContext ctx, String endpointHost) {
        if (ctx == null) {
            return;
        }
        endpointPlainHttp(ctx, ctx.metrics(), endpointHost);
    }

    public static void endpointPlainHttp(BaseExecutionContext ctx, Metrics metrics, String endpointHost) {
        if (ctx == null || metrics == null) {
            return;
        }
        final TlsCapturePolicy policy = resolvePolicy(ctx);
        if (!policy.enabled() || !policy.includePlainHttp()) {
            return;
        }
        endpointPlainHttp(metrics, endpointHost);
    }

    /**
     * Records an unencrypted plain HTTP outbound endpoint connection directly onto {@code metrics}, clearing any
     * prior endpoint TLS facts first.
     */
    public static void endpointPlainHttp(Metrics metrics, String endpointHost) {
        if (metrics == null) {
            return;
        }
        clearEndpoint(metrics);
        putKeyword(metrics, ENDPOINT + "protocol", "HTTP");
        putKeyword(metrics, ENDPOINT + "pqc-readiness", PqcReadiness.NOT_READY.value);
        metrics.putAdditionalMetric("bool_" + ENDPOINT + "offered-pqc", false);
        normalizeHost(endpointHost).ifPresent(host -> putKeyword(metrics, ENDPOINT + "host", host));
    }

    /**
     * Removes all previously recorded endpoint TLS keys so multi-step connectors (Arazzo, redirects, retries)
     * never inherit stale certificate or key-exchange fields from an earlier upstream hop.
     */
    public static void clearEndpoint(Metrics metrics) {
        if (metrics == null) {
            return;
        }
        final Collection<AdditionalMetric> existing = metrics.getAdditionalMetrics();
        if (existing == null || existing.isEmpty()) {
            return;
        }
        final List<AdditionalMetric> retained = existing
            .stream()
            .filter(metric -> metric != null && !isEndpointTlsMetric(metric.name()))
            .toList();
        if (retained.size() != existing.size()) {
            metrics.setAdditionalMetrics(retained);
        }
    }

    private static boolean isEndpointTlsMetric(String name) {
        return name != null && (name.startsWith(KEYWORD_ENDPOINT_PREFIX) || name.startsWith(BOOL_ENDPOINT_PREFIX));
    }

    private static <T> T safeGetComponent(BaseExecutionContext ctx, Class<T> componentClass) {
        try {
            return ctx.getComponent(componentClass);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Map<String, Object> safeGetInternalAttributes(BaseExecutionContext ctx) {
        try {
            return ctx.getInternalAttributes();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String resolveEnvironmentId(BaseExecutionContext ctx, Map<String, Object> internalAttributes) {
        Map<String, Object> attrs = internalAttributes != null ? internalAttributes : safeGetInternalAttributes(ctx);
        if (attrs != null && attrs.get(TlsCapturePolicy.ENVIRONMENT_ATTRIBUTE) instanceof String envId && !envId.isBlank()) {
            return envId;
        }
        try {
            String envId = ctx.getAttribute(ContextAttributes.ATTR_ENVIRONMENT);
            if (envId != null && !envId.isBlank()) {
                return envId;
            }
        } catch (RuntimeException ignored) {
            // Fall through to metrics environment id if attributes are stubbed strictly in tests.
        }
        if (ctx instanceof HttpBaseExecutionContext httpCtx && httpCtx.metrics() != null) {
            final String metricEnv = httpCtx.metrics().getEnvironmentId();
            if (metricEnv != null && !metricEnv.isBlank()) {
                return metricEnv;
            }
        }
        return null;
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

    private static Optional<String> normalizeHost(String host) {
        if (host == null || host.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(host.trim().toLowerCase(Locale.ROOT));
    }

    private static void recordHandshake(
        Metrics metrics,
        String prefix,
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

    private static Certificate[] peerCertificates(SSLSession session) {
        try {
            return session.getPeerCertificates();
        } catch (SSLPeerUnverifiedException noCertificate) {
            // A client without mTLS presents no peer certificate.
            return null;
        }
    }

    private static CertChainMetadata cachedChain(SSLSession session, String cacheKey, Supplier<Certificate[]> chainSupplier) {
        final Object cached = safeGetSessionValue(session, cacheKey);
        if (cached instanceof CertChainMetadata metadata) {
            return metadata;
        }
        final CertChainMetadata extracted = extractChain(chainSupplier.get());
        safePutSessionValue(session, cacheKey, extracted);
        return extracted;
    }

    private static Object safeGetSessionValue(SSLSession session, String key) {
        try {
            return session.getValue(key);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void safePutSessionValue(SSLSession session, String key, Object value) {
        try {
            session.putValue(key, value);
        } catch (RuntimeException ignored) {
            // Read-only or synthetic SSLSession implementations may reject session value mutations.
        }
    }

    private static CertChainMetadata extractChain(Certificate[] chain) {
        if (chain == null || chain.length == 0 || !(chain[0] instanceof X509Certificate leaf)) {
            return CertChainMetadata.EMPTY;
        }
        LeafCertMetadata leafMetadata = LEAF_METADATA_CACHE.getIfPresent(leaf);
        if (leafMetadata == null) {
            leafMetadata = extractLeaf(leaf);
            LEAF_METADATA_CACHE.put(leaf, leafMetadata);
        }

        CaKey weakest = null;
        boolean hasP256Ca = false;
        for (int i = 1; i < chain.length; i++) {
            if (chain[i] instanceof X509Certificate issuer) {
                var candidate = new CaKey(issuer.getPublicKey());
                hasP256Ca |= candidate.isP256();
                if (weakest == null || CaKey.WEAKEST_FIRST.compare(candidate, weakest) < 0) {
                    weakest = candidate;
                }
            }
        }
        if (weakest == null) {
            return new CertChainMetadata(leafMetadata, false, false, null, OptionalInt.empty());
        }
        return new CertChainMetadata(leafMetadata, true, hasP256Ca, weakest.algorithm(), weakest.size());
    }

    private static LeafCertMetadata extractLeaf(X509Certificate leaf) {
        final PublicKey key = leaf.getPublicKey();
        final String keyAlg = key != null ? keyAlgorithm(key) : null;
        final OptionalInt size = key != null ? keySize(key) : OptionalInt.empty();
        final var notAfter = leaf.getNotAfter();
        final String notAfterIso = notAfter != null ? notAfter.toInstant().toString() : null;
        final String fp = fingerprint(leaf).orElse(null);
        return new LeafCertMetadata(keyAlg, size, leaf.getSigAlgName(), notAfterIso, fp);
    }

    private static void recordChain(Metrics metrics, String prefix, CertChainMetadata metadata) {
        if (metadata == null || metadata == CertChainMetadata.EMPTY || metadata.leaf() == null) {
            return;
        }
        final LeafCertMetadata leaf = metadata.leaf();
        recordKey(metrics, prefix, leaf.keyAlg(), leaf.keySize());
        putKeyword(metrics, prefix + "sig-alg", leaf.sigAlg());
        putKeyword(metrics, prefix + "not-after", leaf.notAfter());
        putKeyword(metrics, prefix + "fingerprint", leaf.fingerprint());
        if (metadata.hasCa()) {
            metrics.putAdditionalMetric("bool_" + prefix + "ca-p256", metadata.caUsesP256());
            recordKey(metrics, prefix + "ca-", metadata.caKeyAlg(), metadata.caKeySize());
        }
    }

    private static void recordKey(Metrics metrics, String prefix, String algorithm, OptionalInt size) {
        putKeyword(metrics, prefix + "key-alg", algorithm);
        size.ifPresent(bits -> putKeyword(metrics, prefix + "key-size", String.valueOf(bits)));
    }

    private static String keyAlgorithm(PublicKey key) {
        if (key instanceof EdECKey edwards && edwards.getParams() != null) {
            return edwards.getParams().getName();
        }
        return key.getAlgorithm();
    }

    private static OptionalInt keySize(PublicKey key) {
        return switch (key) {
            case RSAKey rsa -> OptionalInt.of(rsa.getModulus().bitLength());
            case ECKey ec -> ec.getParams() != null && ec.getParams().getCurve() != null
                ? OptionalInt.of(ec.getParams().getCurve().getField().getFieldSize())
                : OptionalInt.empty();
            case EdECKey edwards -> OptionalInt.of(
                edwards.getParams() != null && NamedParameterSpec.ED448.getName().equals(edwards.getParams().getName()) ? 448 : 255
            );
            default -> OptionalInt.empty();
        };
    }

    private static boolean isP256(PublicKey key) {
        if (!(key instanceof ECKey ec) || ec.getParams() == null) {
            return false;
        }
        final EllipticCurve curve = ec.getParams().getCurve();
        if (curve == null || !(curve.getField() instanceof ECFieldFp field)) {
            return false;
        }
        return P256_P.equals(field.getP()) && P256_A.equals(curve.getA()) && P256_B.equals(curve.getB());
    }

    private record LeafCertMetadata(String keyAlg, OptionalInt keySize, String sigAlg, String notAfter, String fingerprint) {}

    private record CertChainMetadata(LeafCertMetadata leaf, boolean hasCa, boolean caUsesP256, String caKeyAlg, OptionalInt caKeySize) {
        private static final CertChainMetadata EMPTY = new CertChainMetadata(null, false, false, null, OptionalInt.empty());
    }

    private record CaKey(PublicKey key, OptionalInt size, boolean p256) {
        private static final Comparator<CaKey> WEAKEST_FIRST = Comparator.comparingInt(CaKey::priority).thenComparingInt(candidate ->
            candidate.size.orElse(Integer.MAX_VALUE)
        );

        private CaKey(PublicKey key) {
            this(key, key != null ? keySize(key) : OptionalInt.empty(), TlsMetrics.isP256(key));
        }

        private String algorithm() {
            return key != null ? keyAlgorithm(key) : null;
        }

        private boolean isP256() {
            return p256;
        }

        private int priority() {
            if (
                (key instanceof RSAKey && size.isPresent() && size.getAsInt() < 2048) ||
                (key instanceof ECKey && size.isPresent() && size.getAsInt() < 256)
            ) {
                return 0;
            }
            return p256 ? 1 : 2;
        }
    }

    /** The SHA-256 of the DER encoding: tells certificates apart without recording who they name. */
    private static Optional<String> fingerprint(X509Certificate certificate) {
        try {
            final byte[] encoded = certificate.getEncoded();
            if (encoded == null) {
                return Optional.empty();
            }
            return Optional.of(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded)));
        } catch (CertificateEncodingException | NoSuchAlgorithmException unreadable) {
            // A certificate that cannot be encoded cannot be told apart: its other facts are still recorded.
            return Optional.empty();
        }
    }

    private static void putKeyword(Metrics metrics, String name, String value) {
        if (value != null) {
            metrics.putAdditionalKeywordMetric("keyword_" + name, value);
        }
    }
}
