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
 * broker username and a Solace registration holds one CN for its whole life, so while such a subscription exists
 * every certificate of the application carries the application's CN: the CN its certificates carried when it
 * subscribed.
 * <p>
 * Statuses are computed from the dates at {@code now}: the stored status is stale until the scheduled job runs.
 */
public final class FederatedMtlsCertificateRules {

    private static final Pattern CN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final String FORMAT_RULE = "a CN must be 8 to 64 characters among letters, digits, '_' and '-'";
    static final String WAYS_TO_A_NEW_CN =
        "A federated mTLS subscription keeps the CN it was created with. To move to a new CN, either subscribe with " +
        "another application that holds the new certificate, then close this application's federated mTLS " +
        "subscriptions (access is not interrupted), or close this application's federated mTLS subscriptions first, " +
        "then replace the certificate and subscribe again (access is interrupted). Each way needs a plan that takes " +
        "new subscriptions and a connected agent.";

    private FederatedMtlsCertificateRules() {}

    /**
     * The CN of an RFC 2253 subject, empty when it has none or several. A value with an escaped character stays
     * escaped: it can never meet the CN format anyway.
     */
    public static Optional<String> commonName(String subject) {
        var commonNames = commonNames(subject);
        return commonNames.size() == 1 ? Optional.of(commonNames.getFirst()) : Optional.empty();
    }

    /**
     * Whether two CNs name the same broker username. Until the broker's behavior is settled, only byte-identical CNs
     * are the same: every CN comparison of these rules goes through this method.
     */
    public static boolean sameCommonName(String a, String b) {
        return a != null && a.equals(b);
    }

    public static boolean isWellFormed(String commonName) {
        return commonName != null && CN_FORMAT.matcher(commonName).matches();
    }

    /**
     * Rules to subscribe to a federated mTLS plan, judged on the application's active and scheduled certificates.
     *
     * @return the broken rules, empty when the application may subscribe
     */
    public static List<String> subscribeViolations(Collection<ClientCertificate> certificates, Instant now) {
        var violations = new ArrayList<String>();
        var live = certificates
            .stream()
            .filter(c -> isActive(c, now) || isScheduled(c, now))
            .toList();
        if (live.stream().noneMatch(c -> isActive(c, now))) {
            violations.add("an active certificate is required to subscribe to a federated mTLS plan");
        }
        var commonNames = new ArrayList<String>();
        for (var certificate : live) {
            var problem = commonNameProblem(certificate);
            if (problem.isPresent()) {
                violations.add(problem.get());
            } else if (commonNames.stream().noneMatch(known -> sameCommonName(known, cn(certificate)))) {
                commonNames.add(cn(certificate));
            }
        }
        if (commonNames.size() > 1) {
            violations.add(
                "the active and scheduled certificates must share one CN, found: " +
                    String.join(", ", commonNames.stream().sorted().toList())
            );
        }
        return violations;
    }

    /**
     * The one CN shared by the application's active and scheduled certificates, empty when they hold none or several.
     */
    public static Optional<String> sharedCommonName(Collection<ClientCertificate> certificates, Instant now) {
        var commonNames = new ArrayList<String>();
        certificates
            .stream()
            .filter(c -> isActive(c, now) || isScheduled(c, now))
            .map(FederatedMtlsCertificateRules::cn)
            .forEach(commonName -> {
                if (commonName == null || commonNames.stream().noneMatch(known -> sameCommonName(known, commonName))) {
                    commonNames.add(commonName);
                }
            });
        return commonNames.size() == 1 ? Optional.ofNullable(commonNames.getFirst()) : Optional.empty();
    }

    /**
     * Rules on a certificate write, judged on the written certificates only: a certificate already on the application
     * that has expired or breaks a rule never blocks the write of another one.
     *
     * @param applicationCommonName the application's CN, {@code null} when unknown
     * @param before the application's certificates before the write
     * @param after the application's certificates after the write, written ones included
     * @param created the certificates the write creates: checked whatever their dates
     * @param redated the certificates the write re-dates: checked unless they stay ended
     * @return the broken rules, empty when the write may proceed
     */
    public static List<String> writeViolations(
        String applicationCommonName,
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> created,
        Collection<ClientCertificate> redated,
        Instant now
    ) {
        var violations = new LinkedHashSet<String>();
        var checked = new ArrayList<>(created);
        redated
            .stream()
            .filter(c -> !isExpired(c, now))
            .forEach(checked::add);
        for (var certificate : checked) {
            var problem = commonNameProblem(certificate);
            if (problem.isPresent()) {
                violations.add(problem.get());
            } else if (applicationCommonName != null && !sameCommonName(cn(certificate), applicationCommonName)) {
                violations.add(otherCommonNameViolation(certificate, applicationCommonName));
            }
        }
        boolean hadActive = before.stream().anyMatch(c -> isActive(c, now));
        boolean keepsActive = after.stream().anyMatch(c -> isActive(c, now));
        if (hadActive && !keepsActive) {
            violations.add("the last active certificate cannot be removed while the application has federated mTLS subscriptions");
        }
        return List.copyOf(violations);
    }

    /**
     * The flag shown on a federated mTLS subscription, judged on the application's certificates, ended ones included.
     * Once the subscription records a CN, only certificates with that CN count: the broker takes no other CN as this
     * registration's username. Only the X.509 expiry is stored, so X.509 validity is an expiry after {@code now}; a
     * certificate without a stored expiry counts as valid.
     *
     * @param recordedCommonName the CN recorded on the subscription, {@code null} when none is: every certificate counts
     * @return empty when a certificate is both active in Gravitee and within its X.509 validity
     */
    public static Optional<FederatedMtlsCertificateFlag> certificateFlag(
        String recordedCommonName,
        Collection<ClientCertificate> certificates,
        Instant now
    ) {
        var x509Valid = certificates
            .stream()
            .filter(c -> recordedCommonName == null || sameCommonName(cn(c), recordedCommonName))
            .filter(c -> !isPastX509Expiry(c, now))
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

    private static Optional<String> commonNameProblem(ClientCertificate certificate) {
        var commonNames = commonNames(certificate.subject());
        if (commonNames.size() > 1) {
            return Optional.of(
                String.format(
                    "certificate '%s' holds several CNs (%s): a federated mTLS subscription needs a certificate with one CN",
                    certificate.name(),
                    String.join(", ", commonNames)
                )
            );
        }
        if (commonNames.isEmpty()) {
            return Optional.of(String.format("certificate '%s' has no CN: %s", certificate.name(), FORMAT_RULE));
        }
        if (!isWellFormed(commonNames.getFirst())) {
            return Optional.of(
                String.format("certificate '%s' has the CN '%s': %s", certificate.name(), commonNames.getFirst(), FORMAT_RULE)
            );
        }
        return Optional.empty();
    }

    /**
     * The warning for the deletion of a certificate while another active one has the same CN: the broker only sees the
     * CN, so it keeps accepting the deleted certificate until its X.509 expiry.
     */
    public static Optional<String> deletionWarning(ClientCertificate deleted, Collection<ClientCertificate> certificates, Instant now) {
        if (isPastX509Expiry(deleted, now)) {
            return Optional.empty();
        }
        return certificates
            .stream()
            .filter(c -> !c.id().equals(deleted.id()))
            .filter(c -> isActive(c, now) && sameCommonName(cn(c), cn(deleted)))
            .findFirst()
            .map(c ->
                String.format(
                    "The broker still accepts the deleted certificate '%s': the certificate '%s' stays active with the same CN '%s', " +
                        "and the broker only sees the CN. To block the deleted certificate, close the subscription, or revoke the " +
                        "certificate at its CA with OCSP checking on the broker.",
                    deleted.name(),
                    c.name(),
                    cn(deleted)
                )
            );
    }

    private static String otherCommonNameViolation(ClientCertificate certificate, String applicationCommonName) {
        return String.format(
            "certificate '%s' has the CN '%s', but the application's CN is '%s' while it has a pending, accepted or paused federated mTLS subscription. %s",
            certificate.name(),
            cn(certificate),
            applicationCommonName,
            WAYS_TO_A_NEW_CN
        );
    }

    private static List<String> commonNames(String subject) {
        var commonNames = new ArrayList<String>();
        if (subject == null) {
            return commonNames;
        }
        for (var attribute : splitUnescaped(subject)) {
            int equals = attribute.indexOf('=');
            if (equals > 0 && "CN".equalsIgnoreCase(attribute.substring(0, equals).trim())) {
                commonNames.add(attribute.substring(equals + 1));
            }
        }
        return commonNames;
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

    private static String cn(ClientCertificate certificate) {
        return commonName(certificate.subject()).orElse(null);
    }

    private static boolean isPastX509Expiry(ClientCertificate certificate, Instant now) {
        return certificate.certificateExpiration() != null && !certificate.certificateExpiration().toInstant().isAfter(now);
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
        return status(certificate, now).isActive();
    }
}
