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

import io.gravitee.apim.core.user.model.IdpSource;
import io.gravitee.apim.core.user.model.User;
import io.gravitee.apim.core.user.model.UserSearchQuery;
import io.gravitee.apim.core.user.query_service.UserQueryService;
import io.gravitee.apim.infra.adapter.SearchUserAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.idp.core.authentication.IdentityManager;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class UserQueryServiceImpl implements UserQueryService {

    private final IdentityManager identityManager;
    private final UserRepository userRepository;

    public UserQueryServiceImpl(IdentityManager identityManager, @Lazy UserRepository userRepository) {
        this.identityManager = identityManager;
        this.userRepository = userRepository;
    }

    @Override
    public List<User> search(UserSearchQuery searchQuery) {
        return identityManager.search(searchQuery.query()).stream().map(SearchUserAdapter.INSTANCE::toUser).toList();
    }

    @Override
    public long countPeople(String organizationId) {
        var criteria = new UserCriteria.Builder()
            .organizationId(organizationId)
            // A suspended user keeps their place: a suspension must not free a seat for someone else.
            .statuses(UserStatus.ACTIVE, UserStatus.PENDING, UserStatus.SUSPENDED)
            .excludedSources(IdpSource.CLOUD_TOKEN.value())
            .excludedServiceAccountSource(IdpSource.GRAVITEE.value())
            .build();
        try {
            return userRepository.search(criteria, new PageableBuilder().pageNumber(0).pageSize(1).build()).getTotalElements();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while trying to count the users of organization " + organizationId, e);
        }
    }
}
