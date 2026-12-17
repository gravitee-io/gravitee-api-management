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

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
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

        @Test
        void should_keep_a_control_character_at_the_end_of_a_certificate_cn_so_that_it_fails_the_format() throws Exception {
            var subject = selfSignedCertificateWithCommonName(CN_A + "\n").getSubjectX500Principal().getName();

            var commonName = FederatedMtlsCertificateRules.commonName(subject);

            assertThat(commonName).isPresent().get().isNotEqualTo(CN_A);
            assertThat(FederatedMtlsCertificateRules.isWellFormed(commonName.orElseThrow())).isFalse();
        }

        private static X509Certificate selfSignedCertificateWithCommonName(String commonName) throws Exception {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            var keyPair = generator.generateKeyPair();
            var name = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, commonName).build();
            var holder = new JcaX509v3CertificateBuilder(
                name,
                BigInteger.ONE,
                Date.from(NOW.minus(1, ChronoUnit.DAYS)),
                Date.from(NOW.plus(1, ChronoUnit.DAYS)),
                name,
                keyPair.getPublic()
            ).build(new JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.getPrivate()));
            return new JcaX509CertificateConverter().getCertificate(holder);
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

    @Test
    void should_treat_only_byte_identical_cns_as_the_same() {
        assertThat(FederatedMtlsCertificateRules.sameCommonName(CN_A, "consumer_alpha")).isTrue();
        assertThat(FederatedMtlsCertificateRules.sameCommonName(CN_A, "Consumer_Alpha")).isFalse();
        assertThat(FederatedMtlsCertificateRules.sameCommonName(null, null)).isFalse();
    }

    @Nested
    class Subscribe {

        @Test
        void should_accept_one_active_certificate_with_a_well_formed_cn() {
            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(cert("c1", CN_A, null, null)), NOW)).isEmpty();
        }

        @Test
        void should_require_an_active_certificate() {
            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(cert("c1", CN_A, days(1), null)), NOW))
                .singleElement()
                .asString()
                .contains("an active certificate is required");
        }

        @Test
        void should_require_one_cn_across_active_certificates_and_name_them() {
            var certificates = List.of(cert("c1", CN_A, null, null), cert("c2", CN_B, null, null));

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(certificates, NOW))
                .singleElement()
                .asString()
                .contains("must share one CN")
                .contains(CN_A)
                .contains(CN_B);
        }

        @Test
        void should_refuse_a_scheduled_certificate_with_another_cn_even_without_overlap() {
            var certificates = List.of(cert("c1", CN_A, null, days(10)), cert("c2", CN_B, days(10), null));

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(certificates, NOW))
                .singleElement()
                .asString()
                .contains("active and scheduled certificates must share one CN");
        }

        @Test
        void should_accept_a_scheduled_renewal_with_the_same_cn() {
            var certificates = List.of(cert("c1", CN_A, null, days(10)), cert("c2", CN_A, days(5), null));

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(certificates, NOW)).isEmpty();
            assertThat(FederatedMtlsCertificateRules.sharedCommonName(certificates, NOW)).contains(CN_A);
        }

        @Test
        void should_refuse_a_badly_formed_cn_and_name_it() {
            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(cert("c1", "bad.cn.value", null, null)), NOW))
                .singleElement()
                .asString()
                .contains("bad.cn.value")
                .contains("8 to 64");
        }

        @Test
        void should_refuse_a_certificate_holding_several_cns() {
            var severalCns = withSubject(cert("c1", CN_A, null, null), "CN=consumer_alpha,CN=consumer-beta,O=Example");

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(List.of(severalCns), NOW))
                .singleElement()
                .asString()
                .contains("several CNs")
                .contains("one CN");
        }

        @Test
        void should_ignore_expired_certificates() {
            var certificates = List.of(cert("c0", CN_B, null, days(-1)), cert("c1", CN_A, null, null));

            assertThat(FederatedMtlsCertificateRules.subscribeViolations(certificates, NOW)).isEmpty();
            assertThat(FederatedMtlsCertificateRules.sharedCommonName(certificates, NOW)).contains(CN_A);
        }

        @Test
        void should_find_no_shared_cn_across_two_cns() {
            var certificates = List.of(cert("c1", CN_A, null, null), cert("c2", CN_B, days(10), null));

            assertThat(FederatedMtlsCertificateRules.sharedCommonName(certificates, NOW)).isEmpty();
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

        private final ClientCertificate activeA = cert("c1", CN_A, null, null);

        @Test
        void should_accept_a_same_cn_certificate_with_any_dates() {
            assertThat(create(List.of(activeA), cert("c2", CN_A, days(-30), days(-1)))).isEmpty();
            assertThat(create(List.of(activeA), cert("c2", CN_A, days(10), null))).isEmpty();
            assertThat(create(List.of(activeA), cert("c2", CN_A, null, null))).isEmpty();
        }

        @Test
        void should_refuse_another_cn_whatever_its_dates_and_name_the_ways_out() {
            for (var otherCn : List.of(
                cert("c2", CN_B, null, null),
                cert("c2", CN_B, days(400), null),
                cert("c2", CN_B, days(-30), days(-1))
            )) {
                assertThat(create(List.of(activeA), otherCn))
                    .singleElement()
                    .asString()
                    .contains("CN '" + CN_B + "'")
                    .contains("the application's CN is '" + CN_A + "'")
                    .contains(FederatedMtlsCertificateRules.WAYS_TO_A_NEW_CN);
            }
        }

        @Test
        void should_refuse_another_cn_when_no_certificate_is_active_any_more() {
            assertThat(create(List.of(), cert("c2", CN_B, null, null))).singleElement().asString().contains("the application's CN");
        }

        @Test
        void should_refuse_a_date_edit_making_an_ended_certificate_with_another_cn_active_or_scheduled_again() {
            assertThat(redate(List.of(activeA), cert("c0", CN_B, null, null))).isNotEmpty();
            assertThat(redate(List.of(activeA), cert("c0", CN_B, days(10), null))).isNotEmpty();
        }

        @Test
        void should_accept_a_date_edit_leaving_a_certificate_with_another_cn_ended() {
            assertThat(redate(List.of(activeA), cert("c0", CN_B, days(-30), days(-2)))).isEmpty();
        }

        @Test
        void should_refuse_a_badly_formed_cn() {
            assertThat(create(List.of(activeA), cert("c2", "bad.cn.value", null, null)))
                .singleElement()
                .asString()
                .contains("bad.cn.value");
        }

        @Test
        void should_refuse_a_certificate_without_cn() {
            assertThat(create(List.of(activeA), withSubject(cert("c2", CN_A, null, null), "O=Example")))
                .singleElement()
                .asString()
                .contains("has no CN");
        }

        @Test
        void should_refuse_a_certificate_holding_several_cns() {
            var severalCns = withSubject(cert("c2", CN_A, null, null), "CN=consumer_alpha,CN=consumer-beta,O=Example");

            assertThat(create(List.of(activeA), severalCns)).singleElement().asString().contains("several CNs");
        }

        @Test
        void should_only_check_the_format_when_the_application_cn_is_unknown() {
            assertThat(
                FederatedMtlsCertificateRules.writeViolations(
                    null,
                    List.of(),
                    List.of(),
                    List.of(cert("c2", CN_B, null, null)),
                    List.of(),
                    NOW
                )
            ).isEmpty();
        }

        @Test
        void should_refuse_a_write_leaving_no_active_certificate() {
            var ended = cert("c1", CN_A, days(-30), days(-1));

            assertThat(
                FederatedMtlsCertificateRules.writeViolations(CN_A, List.of(activeA), List.of(ended), List.of(), List.of(ended), NOW)
            )
                .singleElement()
                .asString()
                .contains("last active certificate");
        }

        @Test
        void should_not_let_an_expired_or_rule_breaking_certificate_block_another_write() {
            var expiredOtherCn = cert("c0", CN_B, null, days(-1));
            var badCn = cert("c2", "bad.cn.value", null, null);
            var activeOtherCn = cert("c3", "consumer_gamma", null, null);
            var before = List.of(expiredOtherCn, badCn, activeA, activeOtherCn);

            assertThat(create(before, cert("c4", CN_A, null, null))).isEmpty();
            assertThat(redate(before, cert("c1", CN_A, days(-10), days(100)))).isEmpty();
            assertThat(
                FederatedMtlsCertificateRules.writeViolations(
                    CN_A,
                    before,
                    List.of(expiredOtherCn, badCn, activeA),
                    List.of(),
                    List.of(),
                    NOW
                )
            ).isEmpty();
        }

        private List<String> create(List<ClientCertificate> before, ClientCertificate written) {
            return FederatedMtlsCertificateRules.writeViolations(CN_A, before, concat(before, written), List.of(written), List.of(), NOW);
        }

        private List<String> redate(List<ClientCertificate> before, ClientCertificate written) {
            return FederatedMtlsCertificateRules.writeViolations(CN_A, before, concat(before, written), List.of(), List.of(written), NOW);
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

            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, certificates, NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null)
            );
        }

        @Test
        void should_flag_no_valid_certificate_when_the_application_has_no_certificate() {
            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, List.of(), NOW))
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

            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, certificates, NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, days(30))
            );
        }

        @Test
        void should_clear_both_flags_with_a_new_active_certificate_of_the_same_cn() {
            var ended = x509(cert("ended", CN_A, days(-60), days(-1)), days(30));
            var renewed = x509(cert("renewed", CN_A, days(-1), null), days(365));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, List.of(ended, renewed), NOW)).isEmpty();
        }

        @Test
        void should_not_flag_a_certificate_active_until_a_future_end_date() {
            var activeWithEnd = x509(cert("active-with-end", CN_A, days(-10), days(20)), days(365));

            assertThat(activeWithEnd.status()).isEqualTo(ClientCertificateStatus.ACTIVE_WITH_END);
            assertThat(FederatedMtlsCertificateRules.certificateFlag(CN_A, List.of(activeWithEnd), NOW)).isEmpty();
        }

        @Test
        void should_flag_no_active_certificate_in_gravitee_without_a_date_when_the_last_certificate_has_no_stored_x509_expiry() {
            var certificates = List.of(cert("ended", CN_A, days(-60), days(-1)));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, certificates, NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, null)
            );
        }

        @Test
        void should_ignore_an_x509_valid_certificate_with_another_cn_than_the_recorded_one() {
            var other = x509(cert("other", CN_B, days(-60), days(-1)), days(90));
            var recorded = x509(cert("recorded", CN_A, days(-60), days(-30)), days(-20));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(CN_A, List.of(other, recorded), NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null)
            );
        }

        @Test
        void should_take_the_broker_date_from_the_recorded_cn_certificates_only() {
            var other = x509(cert("other", CN_B, days(-60), days(-1)), days(90));
            var recorded = x509(cert("recorded", CN_A, days(-60), days(-1)), days(30));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(CN_A, List.of(other, recorded), NOW)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, days(30))
            );
        }

        @Test
        void should_not_let_an_active_certificate_with_another_cn_clear_the_flag() {
            var other = x509(cert("other", CN_B, days(-1), null), days(365));
            var recorded = x509(cert("recorded", CN_A, days(-60), days(-1)), days(30));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(CN_A, List.of(other, recorded), NOW))
                .map(FederatedMtlsCertificateFlag::type)
                .contains(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE);
        }

        @Test
        void should_count_every_certificate_while_no_cn_is_recorded() {
            var other = x509(cert("other", CN_B, days(-1), null), days(365));
            var expired = x509(cert("expired", CN_A, days(-60), days(-1)), days(-1));

            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, List.of(other, expired), NOW)).isEmpty();
        }

        @Test
        void should_count_a_certificate_without_a_stored_x509_expiry_as_valid() {
            assertThat(FederatedMtlsCertificateRules.certificateFlag(null, List.of(cert("active", CN_A, days(-1), null)), NOW)).isEmpty();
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
