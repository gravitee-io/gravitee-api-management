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
package io.gravitee.rest.api.idp.repository.authentication;

import io.gravitee.rest.api.idp.api.authentication.AuthenticationProvider;
import io.gravitee.rest.api.idp.repository.RepositoryIdentityProvider;
import io.gravitee.rest.api.idp.repository.authentication.spring.RepositoryAuthenticationProviderConfiguration;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import java.util.List;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.AbstractUserDetailsAuthenticationProvider;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Import(RepositoryAuthenticationProviderConfiguration.class)
public class RepositoryAuthenticationProvider
    extends AbstractUserDetailsAuthenticationProvider
    implements AuthenticationProvider<org.springframework.security.authentication.AuthenticationProvider> {

    @Autowired
    private UserService userService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    protected void additionalAuthenticationChecks(UserDetails userDetails, UsernamePasswordAuthenticationToken authentication)
        throws AuthenticationException {
        if (authentication.getCredentials() == null) {
            log.debug("Authentication failed: no credentials provided");
            throw new BadCredentialsException(
                messages.getMessage("AbstractUserDetailsAuthenticationProvider.badCredentials", "Bad credentials")
            );
        }

        String presentedPassword = authentication.getCredentials().toString();

        if (!passwordEncoder.matches(presentedPassword, userDetails.getPassword())) {
            log.debug("Authentication failed: password does not match stored value");
            throw new BadCredentialsException(
                messages.getMessage("AbstractUserDetailsAuthenticationProvider.badCredentials", "Bad credentials")
            );
        }
    }

    @Override
    protected UserDetails retrieveUser(String username, UsernamePasswordAuthenticationToken authentication) throws AuthenticationException {
        try {
            UserEntity user = userService.findBySource(
                GraviteeContext.getCurrentOrganization(),
                RepositoryIdentityProvider.PROVIDER_TYPE,
                username,
                true
            );
            if (RepositoryIdentityProvider.PROVIDER_TYPE.equals(user.getSource())) {
                // Bad credentials rather than disabled, so that the next identity provider still gets to try this username.
                if (user.getPassword() == null || Boolean.TRUE.equals(user.getIsServiceAccount())) {
                    throw new BadCredentialsException(
                        messages.getMessage("AbstractUserDetailsAuthenticationProvider.badCredentials", "Bad credentials")
                    );
                }
                if (user.getStatus().toUpperCase().equals("PENDING")) {
                    log.warn("Authentication failed: registration of user '{}' is still awaiting approval", username);
                    throw new DisabledException("User account is awaiting approval");
                }
                if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
                    log.warn("Authentication failed: user '{}' is {}", username, user.getStatus());
                    throw new BadCredentialsException(
                        messages.getMessage("AbstractUserDetailsAuthenticationProvider.badCredentials", "Bad credentials")
                    );
                }
                return mapUserEntityToUserDetails(user);
            } else {
                throw new UserNotFoundException(username);
            }
        } catch (UserNotFoundException notFound) {
            throw new UsernameNotFoundException(String.format("User '%s' not found", username), notFound);
        } catch (AuthenticationException authenticationFailure) {
            throw authenticationFailure;
        } catch (Exception repositoryProblem) {
            log.error("Failed to retrieveUser : {}", username, repositoryProblem);
            throw new InternalAuthenticationServiceException(repositoryProblem.getMessage(), repositoryProblem);
        }
    }

    private UserDetails mapUserEntityToUserDetails(UserEntity userEntity) {
        List<GrantedAuthority> authorities = AuthorityUtils.NO_AUTHORITIES;
        if (userEntity.getRoles() != null && userEntity.getRoles().size() > 0) {
            authorities = AuthorityUtils.commaSeparatedStringToAuthorityList(
                userEntity
                    .getRoles()
                    .stream()
                    .map(r -> r.getScope().name() + ':' + r.getName())
                    .collect(Collectors.joining(","))
            );
        }

        io.gravitee.rest.api.idp.api.authentication.UserDetails userDetails = new io.gravitee.rest.api.idp.api.authentication.UserDetails(
            userEntity.getId(),
            userEntity.getPassword(),
            authorities
        );

        userDetails.setFirstname(userEntity.getFirstname());
        userDetails.setLastname(userEntity.getLastname());
        userDetails.setEmail(userEntity.getEmail());
        userDetails.setSource(RepositoryIdentityProvider.PROVIDER_TYPE);
        userDetails.setSourceId(userEntity.getSourceId());

        return userDetails;
    }

    @Override
    public org.springframework.security.authentication.AuthenticationProvider configure() throws Exception {
        return this;
    }
}
