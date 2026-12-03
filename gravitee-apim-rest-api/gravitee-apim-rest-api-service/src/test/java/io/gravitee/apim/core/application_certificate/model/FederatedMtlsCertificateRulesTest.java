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

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FederatedMtlsCertificateRulesTest {

    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final String CN_A = "consumer_alpha";
    private static final String CN_B = "consumer-beta";

    @Nested
    class CommonName {

        @Test
        void should_read_the_cn_of_an_rfc2253_subject() {
            assertThat(FederatedMtlsCertificateRules.commonName("CN=consumer_alpha,OU=Team,O=Example,C=FR")).contains(CN_A);
        }

        @Test
        void should_find_no_cn_when_the_subject_has_none_or_several() {
            assertThat(FederatedMtlsCertificateRules.commonName("OU=Team,O=Example")).isEmpty();
            assertThat(FederatedMtlsCertificateRules.commonName("CN=consumer_alpha,CN=consumer-beta,O=Example")).isEmpty();
            assertThat(FederatedMtlsCertificateRules.commonName("not a distinguished name")).isEmpty();
            assertThat(FederatedMtlsCertificateRules.commonName(null)).isEmpty();
        }

        @Test
        void should_keep_an_escaped_cn_escaped_so_that_it_fails_the_format() {
            var commonName = FederatedMtlsCertificateRules.commonName("CN=consumer\\,alpha+UID=1,O=Example");

            assertThat(commonName).contains("consumer\\,alpha");
            assertThat(FederatedMtlsCertificateRules.isWellFormed(commonName.orElseThrow())).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = { "abcdefgh", "A_b-1234", "0123456789012345678901234567890123456789012345678901234567890123" })
        void should_accept_a_well_formed_cn(String cn) {
            assertThat(FederatedMtlsCertificateRules.isWellFormed(cn)).isTrue();
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "short",
                "with.dot.inside",
                "user@example",
                "has space",
                "01234567890123456789012345678901234567890123456789012345678901234",
            }
        )
        void should_refuse_a_badly_formed_cn(String cn) {
            assertThat(FederatedMtlsCertificateRules.isWellFormed(cn)).isFalse();
        }
    }

    @Nested
    class Subscribe {

        @Test
        void should_accept_one_active_certificate_with_a_well_formed_cn() {
            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(cert("c1", CN_A, null, null)), NOW)).isEmpty();
        }

        @Test
        void should_require_an_active_certificate() {
            var scheduledOnly = cert("c1", CN_A, days(1), null);
            var expired = cert("c2", CN_A, null, days(-1));

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(scheduledOnly, expired), NOW))
                .singleElement()
                .asString()
                .contains("an active certificate");
        }

        @Test
        void should_require_one_cn_across_active_certificates_and_name_them() {
            var violations = FederatedMtlsCertificateRules.subscribeViolations(
                List.of(cert("c1", CN_A, null, null), cert("c2", CN_B, null, null)),
                NOW
            );

            assertThat(violations).singleElement().asString().contains("one CN").contains(CN_A).contains(CN_B);
        }

        @Test
        void should_refuse_a_badly_formed_active_cn_and_name_it() {
            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(cert("c1", "bad.cn.value", null, null)), NOW))
                .singleElement()
                .asString()
                .contains("bad.cn.value")
                .contains("8 to 64");
        }

        @Test
        void should_refuse_a_scheduled_certificate_breaking_the_rules() {
            var active = cert("c1", CN_A, null, null);
            var scheduledOverlapping = cert("c2", CN_B, days(5), null);
            var scheduledBadCn = cert("c3", "bad.cn.value", days(5), null);

            var violations = FederatedMtlsCertificateRules.subscribeViolations(List.of(active, scheduledOverlapping, scheduledBadCn), NOW);

            assertThat(violations).hasSize(2);
            assertThat(violations.get(0)).contains("c2").contains(CN_B).contains(CN_A);
            assertThat(violations.get(1)).contains("bad.cn.value");
        }

        @Test
        void should_accept_a_scheduled_cn_change_after_the_end_of_the_active_certificate() {
            var active = cert("c1", CN_A, null, days(10));
            var next = cert("c2", CN_B, days(10), null);

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(active, next), NOW)).isEmpty();
        }

        @Test
        void should_ignore_expired_certificates() {
            var expiredOtherCn = cert("c0", CN_B, null, days(-1));
            var active = cert("c1", CN_A, null, null);

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(expiredOtherCn, active), NOW)).isEmpty();
        }

        @Test
        void should_not_check_the_issuer() {
            var active = new ClientCertificate(
                "c1",
                null,
                "app",
                "c1",
                null,
                null,
                null,
                null,
                "pem",
                null,
                "CN=" + CN_A,
                "CN=Any Unknown Issuer,O=Nobody",
                "fp",
                "env",
                ClientCertificateStatus.ACTIVE
            );

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(active), NOW)).isEmpty();
        }
    }

    @Nested
    class Write {

        @Test
        void should_accept_a_same_cn_certificate_with_any_dates() {
            var active = cert("c1", CN_A, null, null);
            var rotated = cert("c2", CN_A, days(-3), days(400));

            assertThat(writeViolations(List.of(active), List.of(active, rotated), rotated)).isEmpty();
        }

        @Test
        void should_refuse_a_badly_formed_cn() {
            var active = cert("c1", CN_A, null, null);
            var bad = cert("c2", "user@example.com", null, null);

            assertThat(writeViolations(List.of(active), List.of(active, bad), bad)).singleElement().asString().contains("user@example.com");
        }

        @Test
        void should_refuse_a_certificate_without_cn() {
            var active = cert("c1", CN_A, null, null);
            var noCn = withSubject(cert("c2", CN_A, null, null), "O=Example");

            assertThat(writeViolations(List.of(active), List.of(active, noCn), noCn)).singleElement().asString().contains("no CN");
        }

        @Test
        void should_refuse_a_different_cn_while_an_active_certificate_has_no_end_date() {
            var active = cert("c1", CN_A, null, null);
            var next = cert("c2", CN_B, days(30), null);

            assertThat(writeViolations(List.of(active), List.of(active, next), next))
                .singleElement()
                .asString()
                .contains(CN_A)
                .contains(CN_B);
        }

        @Test
        void should_refuse_a_different_cn_starting_before_the_latest_end_date() {
            var active = cert("c1", CN_A, null, days(10));
            var scheduled = cert("c2", CN_A, days(5), days(20));
            var next = cert("c3", CN_B, days(15), null);

            assertThat(writeViolations(List.of(active, scheduled), List.of(active, scheduled, next), next)).hasSize(1);
        }

        @Test
        void should_accept_a_different_cn_starting_at_the_latest_end_date() {
            var active = cert("c1", CN_A, null, days(10));
            var scheduled = cert("c2", CN_A, days(5), days(20));
            var next = cert("c3", CN_B, days(20), null);

            assertThat(writeViolations(List.of(active, scheduled), List.of(active, scheduled, next), next)).isEmpty();
        }

        @Test
        void should_refuse_a_date_edit_removing_the_end_date_that_separates_two_cns() {
            var active = cert("c1", CN_A, null, days(10));
            var next = cert("c2", CN_B, days(10), null);
            var edited = cert("c1", CN_A, null, null);

            assertThat(writeViolations(List.of(active, next), List.of(edited, next), edited)).hasSize(1);
        }

        @Test
        void should_refuse_a_date_edit_overlapping_two_cns() {
            var active = cert("c1", CN_A, null, days(10));
            var next = cert("c2", CN_B, days(10), null);
            var edited = cert("c2", CN_B, days(8), null);

            assertThat(writeViolations(List.of(active, next), List.of(active, edited), edited)).hasSize(1);
        }

        @Test
        void should_refuse_a_write_leaving_no_active_certificate() {
            var active = cert("c1", CN_A, null, null);
            var editedToFuture = cert("c1", CN_A, days(3), null);

            assertThat(writeViolations(List.of(active), List.of(editedToFuture), editedToFuture))
                .singleElement()
                .asString()
                .contains("last active certificate");
            assertThat(FederatedMtlsCertificateRules.writeViolations(List.of(active), List.of(), List.of(), NOW))
                .singleElement()
                .asString()
                .contains("last active certificate");
        }

        @Test
        void should_not_let_an_expired_or_rule_breaking_certificate_block_another_write() {
            var expiredOtherCn = cert("c0", CN_B, null, days(-1));
            var badCn = cert("c1", "bad.cn.value", null, null);
            var activeA = cert("c2", CN_A, null, null);
            var activeOtherCn = cert("c3", "consumer_gamma", null, null);
            var before = List.of(expiredOtherCn, badCn, activeA, activeOtherCn);

            var upload = cert("c4", CN_A, null, null);
            assertThat(writeViolations(before, concat(before, upload), upload)).isEmpty();

            var redated = cert("c2", CN_A, days(-10), days(100));
            assertThat(writeViolations(before, List.of(expiredOtherCn, badCn, redated, activeOtherCn), redated)).isEmpty();

            assertThat(
                FederatedMtlsCertificateRules.writeViolations(before, List.of(expiredOtherCn, badCn, activeA), List.of(), NOW)
            ).isEmpty();
        }

        @Test
        void should_check_written_certificates_against_each_other() {
            var a = cert("c1", CN_A, null, null);
            var b = cert("c2", CN_B, null, null);

            assertThat(FederatedMtlsCertificateRules.writeViolations(List.of(), List.of(a, b), List.of(a, b), NOW)).isNotEmpty();
        }

        private List<String> writeViolations(List<ClientCertificate> before, List<ClientCertificate> after, ClientCertificate written) {
            return FederatedMtlsCertificateRules.writeViolations(before, after, List.of(written), NOW);
        }
    }

    @Nested
    class CertificateFlag {

        @Test
        void should_flag_no_valid_certificate_when_no_certificate_is_within_its_x509_validity() {
            var certificates = List.of(
                x509(cert("active", CN_A, days(-30), null), days(-1)),
                x509(cert("ended", CN_A, days(-60), days(-30)), days(-20))
            );

            assertThat(FederatedMtlsCertificateRules.certificateFlag(certificates, NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null)
            );
        }

        @Test
        void should_flag_no_valid_certificate_when_the_application_has_no_certificate() {
            assertThat(FederatedMtlsCertificateRules.certificateFlag(List.of(), NOW))
                .map(FederatedMtlsCertificateFlag::type)
                .contains(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE);
        }

        @Test
        void should_flag_no_active_certificate_in_gravitee_until_the_latest_x509_expiry() {
            var certificates = List.of(
                x509(cert("older", CN_A, days(-90), days(-40)), days(10)),
                x509(cert("last", CN_A, days(-40), days(-1)), days(30)),
                x509(cert("x509-expired", CN_A, days(-10), null), days(-2))
            );

            assertThat(FederatedMtlsCertificateRules.certificateFlag(certificates, NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, days(30))
            );
        }

        @Test
        void should_clear_both_flags_with_a_new_active_certificate_of_the_same_cn() {
            var ended = x509(cert("ended", CN_A, days(-60), days(-1)), days(30));
            var renewed = x509(cert("renewed", CN_A, days(-1), null), days(365));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(List.of(ended, renewed), NOW)).isEmpty();
        }

        @Test
        void should_count_a_certificate_without_a_stored_x509_expiry_as_valid() {
            assertThat(FederatedMtlsCertificateRules.certificateFlag(List.of(cert("active", CN_A, days(-1), null)), NOW)).isEmpty();
        }
    }

    private static ClientCertificate x509(ClientCertificate c, Date certificateExpiration) {
        return new ClientCertificate(
            c.id(),
            c.crossId(),
            c.applicationId(),
            c.name(),
            c.startsAt(),
            c.endsAt(),
            c.createdAt(),
            c.updatedAt(),
            c.certificate(),
            certificateExpiration,
            c.subject(),
            c.issuer(),
            c.fingerprint(),
            c.environmentId(),
            c.status()
        );
    }

    private static List<ClientCertificate> concat(List<ClientCertificate> list, ClientCertificate certificate) {
        var all = new ArrayList<>(list);
        all.add(certificate);
        return all;
    }

    private static Date days(int days) {
        return Date.from(NOW.plus(days, ChronoUnit.DAYS));
    }

    private static ClientCertificate withSubject(ClientCertificate c, String subject) {
        return new ClientCertificate(
            c.id(),
            c.crossId(),
            c.applicationId(),
            c.name(),
            c.startsAt(),
            c.endsAt(),
            c.createdAt(),
            c.updatedAt(),
            c.certificate(),
            c.certificateExpiration(),
            subject,
            c.issuer(),
            c.fingerprint(),
            c.environmentId(),
            c.status()
        );
    }

    static ClientCertificate cert(String id, String cn, Date startsAt, Date endsAt) {
        return new ClientCertificate(
            id,
            null,
            "app",
            id,
            startsAt,
            endsAt,
            null,
            null,
            "pem",
            null,
            "CN=" + cn + ",O=Example",
            "CN=Example CA",
            "fp-" + id,
            "env",
            ClientCertificateStatus.computeStatus(startsAt, endsAt, NOW)
        );
    }
}
