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
package io.gravitee.rest.api.idp.ldap.lookup;

import io.gravitee.rest.api.idp.ldap.utils.LdapUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AbstractFactoryBean;
import org.springframework.core.env.Environment;
import org.springframework.ldap.core.support.LdapContextSource;
import org.springframework.security.ldap.DefaultSpringSecurityContextSource;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class LdapContextSourceFactory extends AbstractFactoryBean<LdapContextSource> {

    @Autowired
    private Environment environment;

    private LdapContextSource ldapContextSource;

    @Override
    public Class<?> getObjectType() {
        return LdapContextSource.class;
    }

    @Override
    protected LdapContextSource createInstance() {
        DefaultSpringSecurityContextSource contextSource = new DefaultSpringSecurityContextSource(LdapUtils.providerUrl(environment));
        String managerDn = environment.getProperty("context.username");
        if (managerDn != null) {
            String managerPassword = environment.getProperty("context.password");
            if (managerPassword == null) {
                throw new IllegalStateException("LDAP identity provider: context.password is required if context.username is supplied");
            }
            contextSource.setUserDn(managerDn);
            contextSource.setPassword(managerPassword);
        }

        ldapContextSource = contextSource;
        return ldapContextSource;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        super.afterPropertiesSet();

        ldapContextSource.afterPropertiesSet();
    }
}
