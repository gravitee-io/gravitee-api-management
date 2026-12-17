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
package io.gravitee.apim.infra.tls_capture;

import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.apim.core.tls_capture.service_provider.GatewayTlsReadinessProvider;
import io.gravitee.rest.api.model.InstanceEntity;
import io.gravitee.rest.api.model.InstanceState;
import io.gravitee.rest.api.service.InstanceService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Discovers live gateway instances via {@link InstanceService} and evaluates each node's Java/OpenSSL runtime for
 * native ML-KEM post-quantum support and TLS capture hook compatibility.
 */
@CustomLog
@Service
@RequiredArgsConstructor
public class InstanceGatewayTlsReadinessProvider implements GatewayTlsReadinessProvider {

    private static final Pattern LEGACY_JAVA_MAJOR = Pattern.compile("^1\\.(\\d+)");
    private static final Pattern MODERN_JAVA_MAJOR = Pattern.compile("^(\\d+)");
    private static final Pattern SEMVER = Pattern.compile("(\\d+)\\.(\\d+)");
    private static final int MIN_PQC_JAVA_MAJOR = 24;
    private static final int MIN_CAPTURE_APIM_MAJOR = 4;
    private static final int MIN_CAPTURE_APIM_MINOR = 15;
    private static final String TLS_CAPTURE_ENABLED_PROPERTY = "tls.capture.enabled";
    private static final List<String> OPENSSL_VERSION_KEYS = List.of(
        "openssl.version",
        "io.netty.handler.ssl.openssl.version",
        "netty.tcnative.openssl.version"
    );

    private final InstanceService instanceService;

    @Override
    public List<GatewayTlsReadiness> listGateways(String organizationId, String environmentId, boolean captureActive) {
        var executionContext = new ExecutionContext(organizationId, environmentId);
        return instanceService
            .findAllStarted(executionContext)
            .stream()
            .map(instance -> toReadiness(instance, captureActive))
            .sorted(
                Comparator.comparing(GatewayTlsReadiness::hostname, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)).thenComparing(
                    GatewayTlsReadiness::id,
                    Comparator.nullsLast(String::compareTo)
                )
            )
            .toList();
    }

    private static GatewayTlsReadiness toReadiness(InstanceEntity instance, boolean captureActive) {
        var props = instance.getSystemProperties() == null ? Map.<String, String>of() : instance.getSystemProperties();
        var javaVersion = firstNonBlank(props.get("java.version"), props.get("java.runtime.version"));
        var osName = firstNonBlank(props.get("os.name"), null);
        var capability = assessPqcCapability(javaVersion, props);
        var started = instance.getState() == InstanceState.STARTED;
        var captureHookActive =
            captureActive && started && supportsTlsCaptureHook(instance.getVersion()) && isGatewayTlsCaptureEnabled(props);

        return new GatewayTlsReadiness(
            instance.getId(),
            instance.getHostname(),
            instance.getIp(),
            instance.getVersion(),
            javaVersion,
            osName,
            instance.getTags() == null ? List.of() : List.copyOf(instance.getTags()),
            instance.getStartedAt() == null ? null : instance.getStartedAt().toInstant(),
            instance.getLastHeartbeatAt() == null ? null : instance.getLastHeartbeatAt().toInstant(),
            instance.getState() == null ? "unknown" : instance.getState().name().toLowerCase(Locale.ROOT),
            capability.capable(),
            capability.reason(),
            captureHookActive
        );
    }

    static boolean isGatewayTlsCaptureEnabled(Map<String, String> systemProperties) {
        var advertised = systemProperties.get(TLS_CAPTURE_ENABLED_PROPERTY);
        if (advertised != null && !advertised.isBlank()) {
            return "true".equalsIgnoreCase(advertised.trim());
        }
        // Gateway heartbeats carry JVM system properties; nodes configured via gravitee.yml / env vars omit the key.
        return true;
    }

    static Capability assessPqcCapability(String javaVersion, Map<String, String> systemProperties) {
        var major = parseJavaMajor(javaVersion);
        if (major >= MIN_PQC_JAVA_MAJOR) {
            return new Capability(true, "JDK " + javaVersion + " supports native ML-KEM hybrid key exchange");
        }
        var openSslVersion = findOpenSslVersion(systemProperties);
        if (openSslVersion != null && isOpenSslPqcCapable(openSslVersion)) {
            return new Capability(true, "OpenSSL " + openSslVersion + " supports ML-KEM hybrid key exchange");
        }
        if (major > 0) {
            return new Capability(false, "JDK " + javaVersion + " lacks native ML-KEM (requires JDK 24+ or OpenSSL 3.5+)");
        }
        return new Capability(false, "Runtime version not reported");
    }

    static boolean supportsTlsCaptureHook(String apimVersion) {
        if (apimVersion == null || apimVersion.isBlank()) {
            return false;
        }
        var matcher = SEMVER.matcher(apimVersion.trim());
        if (!matcher.find()) {
            return false;
        }
        try {
            var major = Integer.parseInt(matcher.group(1));
            var minor = Integer.parseInt(matcher.group(2));
            return major > MIN_CAPTURE_APIM_MAJOR || (major == MIN_CAPTURE_APIM_MAJOR && minor >= MIN_CAPTURE_APIM_MINOR);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    static int parseJavaMajor(String javaVersion) {
        if (javaVersion == null || javaVersion.isBlank()) {
            return -1;
        }
        var trimmed = javaVersion.trim();
        try {
            var legacy = LEGACY_JAVA_MAJOR.matcher(trimmed);
            if (legacy.find()) {
                return Integer.parseInt(legacy.group(1));
            }
            var modern = MODERN_JAVA_MAJOR.matcher(trimmed);
            if (modern.find()) {
                return Integer.parseInt(modern.group(1));
            }
        } catch (NumberFormatException ignored) {
            return -1;
        }
        return -1;
    }

    static String findOpenSslVersion(Map<String, String> systemProperties) {
        if (systemProperties == null || systemProperties.isEmpty()) {
            return null;
        }
        for (var key : OPENSSL_VERSION_KEYS) {
            var candidate = extractSemverVersion(systemProperties.get(key));
            if (candidate != null) {
                return candidate;
            }
        }
        for (var entry : systemProperties.entrySet()) {
            var key = entry.getKey();
            if (key != null && key.toLowerCase(Locale.ROOT).contains("openssl")) {
                var candidate = extractSemverVersion(entry.getValue());
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static String extractSemverVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        var trimmed = raw.trim();
        return SEMVER.matcher(trimmed).find() ? trimmed : null;
    }

    private static boolean isOpenSslPqcCapable(String version) {
        var matcher = SEMVER.matcher(version);
        if (!matcher.find()) {
            return false;
        }
        try {
            var major = Integer.parseInt(matcher.group(1));
            var minor = Integer.parseInt(matcher.group(2));
            return major > 3 || (major == 3 && minor >= 5);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        return fallback != null && !fallback.isBlank() ? fallback.trim() : null;
    }

    record Capability(boolean capable, String reason) {}
}
