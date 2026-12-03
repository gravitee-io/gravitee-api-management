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
package io.gravitee.apim.core.application_certificate.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Certificate rules of an application with federated mTLS subscriptions. The certificate CN is the application's
 * broker username, so the application holds one CN at a time and every CN meets the broker's username format.
 * <p>
 * Statuses are computed from the dates at {@code now}: the stored status is stale until the scheduled job runs.
 */
public final class FederatedMtlsCertificateRules {

    private static final Pattern CN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final String FORMAT_RULE = "a CN must be 8 to 64 characters among letters, digits, '_' and '-'";

    private FederatedMtlsCertificateRules() {}

    /**
     * The CN of an RFC 2253 subject, empty when it has none or several. A value with an escaped character stays
     * escaped: it can never meet the CN format anyway.
     */
    public static Optional<String> commonName(String subject) {
        if (subject == null) {
            return Optional.empty();
        }
        var commonNames = new ArrayList<String>();
        for (var attribute : splitUnescaped(subject)) {
            int equals = attribute.indexOf('=');
            if (equals > 0 && "CN".equalsIgnoreCase(attribute.substring(0, equals).trim())) {
                commonNames.add(attribute.substring(equals + 1).trim());
            }
        }
        return commonNames.size() == 1 ? Optional.of(commonNames.getFirst()) : Optional.empty();
    }

    private static List<String> splitUnescaped(String subject) {
        var attributes = new ArrayList<String>();
        var current = new StringBuilder();
        boolean escaped = false;
        for (char character : subject.toCharArray()) {
            if (escaped) {
                current.append(character);
                escaped = false;
            } else if (character == '\\') {
                current.append(character);
                escaped = true;
            } else if (character == ',' || character == '+') {
                attributes.add(current.toString());
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        attributes.add(current.toString());
        return attributes;
    }

    public static boolean isWellFormed(String commonName) {
        return commonName != null && CN_FORMAT.matcher(commonName).matches();
    }

    /**
     * Rules to subscribe to a federated mTLS plan, judged on all the application's certificates.
     *
     * @return the broken rules, empty when the application may subscribe
     */
    public static List<String> subscribeViolations(Collection<ClientCertificate> certificates, Instant now) {
        var violations = new ArrayList<String>();
        var live = certificates
            .stream()
            .filter(c -> !isExpired(c, now))
            .toList();
        var active = live
            .stream()
            .filter(c -> isActive(c, now))
            .toList();

        if (active.isEmpty()) {
            violations.add("an active certificate is required to subscribe to a federated mTLS plan");
        } else {
            var activeCommonNames = active.stream().map(FederatedMtlsCertificateRules::label).distinct().sorted().toList();
            if (activeCommonNames.size() > 1) {
                violations.add("the active certificates must share one CN, found: " + String.join(", ", activeCommonNames));
            } else if (!isWellFormed(cn(active.getFirst()))) {
                violations.add(formatViolation(active.getFirst()));
            }
        }

        live
            .stream()
            .filter(c -> isScheduled(c, now))
            .forEach(scheduled -> {
                if (!isWellFormed(cn(scheduled))) {
                    violations.add(formatViolation(scheduled));
                    return;
                }
                live
                    .stream()
                    .filter(other -> other != scheduled && isWellFormed(cn(other)) && !cn(other).equals(cn(scheduled)))
                    .filter(other -> overlap(scheduled, other))
                    .forEach(other -> violations.add(twoCnsViolation(scheduled, other)));
            });
        return violations;
    }

    /**
     * Rules on a certificate write, judged on the written certificates only: an expired certificate, or one already
     * breaking a rule before the write, never blocks the write of another one.
     *
     * @param before the application's certificates before the write
     * @param after the application's certificates after the write, written ones included
     * @param written the certificates created or re-dated by the write
     * @return the broken rules, empty when the write may proceed
     */
    public static List<String> writeViolations(
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> written,
        Instant now
    ) {
        var violations = new LinkedHashSet<String>();
        var liveWritten = written
            .stream()
            .filter(c -> !isExpired(c, now))
            .toList();
        var comparable = new ArrayList<ClientCertificate>();
        after
            .stream()
            .filter(c -> !written.contains(c) && !isExpired(c, now) && !brokeRuleBefore(c, before, now))
            .forEach(comparable::add);

        for (var certificate : liveWritten) {
            if (!isWellFormed(cn(certificate))) {
                violations.add(formatViolation(certificate));
                continue;
            }
            comparable
                .stream()
                .filter(other -> !cn(other).equals(cn(certificate)) && overlap(certificate, other))
                .forEach(other -> violations.add(twoCnsViolation(certificate, other)));
            comparable.add(certificate);
        }

        boolean hadActive = before.stream().anyMatch(c -> isActive(c, now));
        boolean keepsActive = after.stream().anyMatch(c -> isActive(c, now));
        if (hadActive && !keepsActive) {
            violations.add("the last active certificate cannot be removed while the application has federated mTLS subscriptions");
        }
        return List.copyOf(violations);
    }

    /**
     * The flag shown on the application's federated mTLS subscriptions, judged on all its certificates, ended ones
     * included. Only the X.509 expiry is stored, so X.509 validity is an expiry after {@code now}; a certificate
     * without a stored expiry counts as valid.
     *
     * @return empty when a certificate is both active in Gravitee and within its X.509 validity
     */
    public static Optional<FederatedMtlsCertificateFlag> certificateFlag(Collection<ClientCertificate> certificates, Instant now) {
        var x509Valid = certificates
            .stream()
            .filter(c -> c.certificateExpiration() == null || c.certificateExpiration().toInstant().isAfter(now))
            .toList();
        if (x509Valid.isEmpty()) {
            return Optional.of(new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null));
        }
        if (x509Valid.stream().anyMatch(c -> isActive(c, now))) {
            return Optional.empty();
        }
        var brokerAcceptsUntil = x509Valid
            .stream()
            .map(ClientCertificate::certificateExpiration)
            .filter(Objects::nonNull)
            .max(Comparator.naturalOrder())
            .orElse(null);
        return Optional.of(
            new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, brokerAcceptsUntil)
        );
    }

    private static boolean brokeRuleBefore(ClientCertificate certificate, Collection<ClientCertificate> before, Instant now) {
        var previous = before
            .stream()
            .filter(c -> Objects.equals(c.id(), certificate.id()))
            .findFirst()
            .orElse(certificate);
        if (!isWellFormed(cn(previous))) {
            return true;
        }
        return before
            .stream()
            .filter(other -> !Objects.equals(other.id(), previous.id()) && !isExpired(other, now) && isWellFormed(cn(other)))
            .anyMatch(other -> !cn(other).equals(cn(previous)) && overlap(previous, other));
    }

    private static String twoCnsViolation(ClientCertificate certificate, ClientCertificate other) {
        return String.format(
            "certificate '%s' (CN %s) would be active at the same time as certificate '%s' (CN %s): a certificate with another CN must start at or after the end date of every active and scheduled certificate",
            certificate.name(),
            cn(certificate),
            other.name(),
            cn(other)
        );
    }

    private static String formatViolation(ClientCertificate certificate) {
        return cn(certificate) == null
            ? String.format("certificate '%s' has no CN, or more than one: %s", certificate.name(), FORMAT_RULE)
            : String.format("certificate '%s' has the CN '%s': %s", certificate.name(), cn(certificate), FORMAT_RULE);
    }

    private static String cn(ClientCertificate certificate) {
        return commonName(certificate.subject()).orElse(null);
    }

    private static String label(ClientCertificate certificate) {
        return commonName(certificate.subject()).orElse("(no CN)");
    }

    private static boolean overlap(ClientCertificate a, ClientCertificate b) {
        return start(a).isBefore(end(b)) && start(b).isBefore(end(a));
    }

    private static Instant start(ClientCertificate certificate) {
        return certificate.startsAt() == null ? Instant.MIN : certificate.startsAt().toInstant();
    }

    private static Instant end(ClientCertificate certificate) {
        return certificate.endsAt() == null ? Instant.MAX : certificate.endsAt().toInstant();
    }

    private static ClientCertificateStatus status(ClientCertificate certificate, Instant now) {
        return ClientCertificateStatus.computeStatus(certificate.startsAt(), certificate.endsAt(), now);
    }

    private static boolean isExpired(ClientCertificate certificate, Instant now) {
        return status(certificate, now) == ClientCertificateStatus.REVOKED;
    }

    private static boolean isScheduled(ClientCertificate certificate, Instant now) {
        return status(certificate, now) == ClientCertificateStatus.SCHEDULED;
    }

    private static boolean isActive(ClientCertificate certificate, Instant now) {
        var status = status(certificate, now);
        return status == ClientCertificateStatus.ACTIVE || status == ClientCertificateStatus.ACTIVE_WITH_END;
    }
}
