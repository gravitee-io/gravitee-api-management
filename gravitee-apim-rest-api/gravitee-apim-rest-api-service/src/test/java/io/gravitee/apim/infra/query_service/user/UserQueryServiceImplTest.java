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
package io.gravitee.apim.infra.query_service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.idp.core.authentication.IdentityManager;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserQueryServiceImplTest {

    private static final String ORG_ID = "org-id";

    @Mock
    private IdentityManager identityManager;

    @Mock
    private UserRepository userRepository;

    private UserQueryServiceImpl cut;

    @BeforeEach
    void setUp() {
        cut = new UserQueryServiceImpl(identityManager, userRepository);
    }

    @Test
    void should_count_the_active_pending_and_suspended_people_of_the_organization() throws TechnicalException {
        when(userRepository.search(any(), any())).thenReturn(new Page<>(List.<User>of(), 0, 1, 7));

        assertThat(cut.countPeople(ORG_ID)).isEqualTo(7);

        var criteria = ArgumentCaptor.forClass(UserCriteria.class);
        var pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository).search(criteria.capture(), pageable.capture());
        assertThat(criteria.getValue().getOrganizationId()).isEqualTo(ORG_ID);
        assertThat(criteria.getValue().getStatuses()).containsExactlyInAnyOrder(
            UserStatus.ACTIVE,
            UserStatus.PENDING,
            UserStatus.SUSPENDED
        );
        assertThat(criteria.getValue().getExcludedSources()).containsExactly("cloud-token");
        assertThat(criteria.getValue().getExcludedServiceAccountSource()).isEqualTo("gravitee");
        assertThat(pageable.getValue().pageSize()).isEqualTo(1);
    }

    @Test
    void should_report_a_repository_failure() throws TechnicalException {
        when(userRepository.search(any(), any())).thenThrow(new TechnicalException("down"));

        assertThatThrownBy(() -> cut.countPeople(ORG_ID)).isInstanceOf(TechnicalManagementException.class);
    }
}
