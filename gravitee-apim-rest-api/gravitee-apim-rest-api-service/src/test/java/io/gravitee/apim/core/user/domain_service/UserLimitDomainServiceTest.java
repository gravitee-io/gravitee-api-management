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
package io.gravitee.apim.core.user.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.LicenseFixtures;
import inmemory.UserQueryServiceInMemory;
import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.user.model.IdpSource;
import io.gravitee.apim.core.user.model.UserQuota;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UserLimitDomainServiceTest {

    private static final String ORG_ID = "org-1";

    private final LicenseManager licenseManager = mock(LicenseManager.class);
    private final UserQueryServiceInMemory users = new UserQueryServiceInMemory();
    private UserLimitDomainService cut;

    @BeforeEach
    void setUp() {
        cut = new UserLimitDomainService(licenseManager, users);
    }

    @Test
    void should_allow_a_user_below_the_limit() {
        givenLicense(LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 3));
        givenPeople(2);

        assertThatCode(() -> cut.ensureCanCreate(ORG_ID)).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_a_user_at_the_limit() {
        givenLicense(LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 3));
        givenPeople(3);

        assertThatThrownBy(() -> cut.ensureCanCreate(ORG_ID))
            .isInstanceOfSatisfying(UserLimitReachedException.class, e -> {
                assertThat(e.getTechnicalCode()).isEqualTo("user.limitReached");
                assertThat(e.getParameters()).containsEntry("limit", "3");
            })
            .hasMessage("The license allows 3 users in this organization");
    }

    @Test
    void should_read_the_limit_the_license_tier_sets_by_default() {
        givenLicense(LicenseFixtures.aLicenseWithTierAttribute("gamma-users-max", 1L));
        givenPeople(1);

        assertThatThrownBy(() -> cut.ensureCanCreate(ORG_ID)).isInstanceOf(UserLimitReachedException.class);
    }

    @Test
    void should_set_no_limit_when_the_license_has_no_users_max_attribute() {
        givenLicense(LicenseFixtures.anEnterpriseLicense());
        givenPeople(50);

        assertThatCode(() -> cut.ensureCanCreate(ORG_ID)).doesNotThrowAnyException();
    }

    @Test
    void should_set_no_limit_without_a_license() {
        givenLicense(null);
        givenPeople(50);

        assertThatCode(() -> cut.ensureCanCreate(ORG_ID)).doesNotThrowAnyException();
    }

    @Test
    void should_count_neither_archived_users_nor_cloud_token_users_nor_other_organizations() {
        givenLicense(LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 1));
        users.initWith(
            List.of(
                user("archived", ORG_ID, "ARCHIVED", IdpSource.GRAVITEE),
                user("rejected", ORG_ID, "REJECTED", IdpSource.GRAVITEE),
                user("token", ORG_ID, "ACTIVE", IdpSource.CLOUD_TOKEN),
                user("elsewhere", "org-2", "ACTIVE", IdpSource.GRAVITEE)
            )
        );

        assertThatCode(() -> cut.ensureCanCreate(ORG_ID)).doesNotThrowAnyException();
    }

    @Test
    void should_count_pending_users() {
        givenLicense(LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 1));
        users.initWith(List.of(user("invited", ORG_ID, "PENDING", IdpSource.GRAVITEE)));

        assertThatThrownBy(() -> cut.ensureCanCreate(ORG_ID)).isInstanceOf(UserLimitReachedException.class);
    }

    @Test
    void should_report_the_people_and_the_limit() {
        givenLicense(LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 3));
        givenPeople(2);

        assertThat(cut.quota(ORG_ID)).isEqualTo(new UserQuota(2, 3));
        assertThat(cut.quota(ORG_ID).reached()).isFalse();
    }

    @Test
    void should_report_no_limit_when_the_license_sets_none() {
        givenLicense(LicenseFixtures.anEnterpriseLicense());
        givenPeople(2);

        assertThat(cut.quota(ORG_ID).limit()).isNull();
        assertThat(cut.quota(ORG_ID).reached()).isFalse();
    }

    @Test
    void should_not_count_gravitee_service_accounts_and_cloud_token_users_as_people() {
        assertThat(UserLimitDomainService.countsAsPerson("gravitee", false)).isTrue();
        assertThat(UserLimitDomainService.countsAsPerson(null, false)).isTrue();
        assertThat(UserLimitDomainService.countsAsPerson("gravitee", true)).isFalse();
        assertThat(UserLimitDomainService.countsAsPerson("oidc", true)).isTrue();
        assertThat(UserLimitDomainService.countsAsPerson("cloud-token", false)).isFalse();
    }

    private void givenLicense(License license) {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORG_ID)).thenReturn(license);
    }

    private void givenPeople(int count) {
        users.initWith(
            IntStream.range(0, count)
                .mapToObj(i -> user("user-" + i, ORG_ID, "ACTIVE", IdpSource.GRAVITEE))
                .toList()
        );
    }

    private static BaseUserEntity user(String id, String organizationId, String status, IdpSource source) {
        var user = new BaseUserEntity();
        user.setId(id);
        user.setOrganizationId(organizationId);
        user.setStatus(status);
        user.setSource(source);
        user.setSourceId(id);
        return user;
    }
}
