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
package io.gravitee.apim.core.secret.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.secret.domain_service.GatewaySecretRef.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class GatewaySecretRefTest {

    // The cases the gateway's own parser is tested with.
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = {
            "{#secrets.get('/vault/secrets/partners/apikeys:tesco')}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get( '/vault/secrets/partners/apikeys:tesco'  )}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get(/vault/secrets/partners/apikeys:tesco)}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get(''/vault/secrets/partners/apikeys:tesco''')}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get('/vault/secrets/partners/apikeys', 'tesco')}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get(   '/vault/secrets/partners/apikeys',    'tesco' )}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get('/vault/secrets/partners/apikeys,tesco''')}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get(/vault/secrets/partners/apikeys,tesco)}|URI|/vault/secrets/partners/apikeys|tesco",
            "{#secrets.get('/vault/secrets/partners/apikeys', #context.attributes['secret-key'])}|URI|/vault/secrets/partners/apikeys|#context.attributes['secret-key']",
            "{#secrets.get('partners-apikeys')}|NAME|partners-apikeys|",
            "{#secrets.get('partners-apikeys', #context.attributes['secret-key'])}|NAME|partners-apikeys|#context.attributes['secret-key']",
            "{#secrets.get(#context.attributes['secret-uri'])}|EL|#context.attributes['secret-uri']|",
            "{#secrets.get('partners-apikeys', child('foobar'))}|NAME|partners-apikeys|",
            "{#secrets.get('partners-apikeys', child(#context.attributes['secret-uri']), 'reloadOnChange=true')}|NAME|partners-apikeys|",
            "{#secrets.get('/vault/secrets/partners/apikeys:tesco?reloadOnChange=true&renewable=true')}|URI|/vault/secrets/partners/apikeys|tesco",
        }
    )
    void should_read_a_reference_as_the_gateway_does(String reference, Kind kind, String spec, String key) {
        var read = GatewaySecretRef.read(reference);

        assertThat(read.kind()).isEqualTo(kind);
        assertThat(read.spec()).isEqualTo(spec);
        assertThat(read.key()).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{#secrets.get('/foo/bar')}",
            "{#secrets.get('partners-apikeys', 'secret-uri'))}",
            "{#secrets.get()}",
            "{#secrets.get('')}",
            "{#secrets.get( )}",
            "{#secrets.get('/foo',)}",
            "{#secrets.get('/foo', )}",
            "{#secrets.get('/foo',' ')}",
            "{#secrets.get('foo',child('')}",
            "{#secrets.get('partners-apikeys', child('\t'))}",
        }
    )
    void should_not_read_a_reference_the_gateway_refuses(String reference) {
        assertThat(GatewaySecretRef.read(reference).kind()).isEqualTo(Kind.UNREADABLE);
    }

    @Test
    void should_keep_the_first_argument_of_a_reference_the_gateway_refuses_for_an_empty_second_one() {
        var read = GatewaySecretRef.read("{#secrets.get('/vault/secret/db',)}");

        assertThat(read.kind()).isEqualTo(Kind.UNREADABLE);
        assertThat(read.spec()).isEqualTo("/vault/secret/db");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=').concat('')}",
            "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=') + ('')}",
            "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=' + #context.attributes['k'])}",
            "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=\",\"b\":\")}",
            "{#secrets.get(/gravitee/credential.cred-1.token,value?envId=env-id)}",
        }
    )
    void should_read_the_path_the_gateway_resolves_whatever_follows_it(String reference) {
        assertThat(GatewaySecretRef.read(reference).path()).contains("/gravitee/credential.cred-1.token:value?envId=env-id");
    }

    @Test
    void should_read_the_environment_the_gateway_binds_a_reference_to_from_its_last_query() {
        var read = GatewaySecretRef.read(
            "{#secrets.get('/gravitee/credential.cred-1.token:value?renewable=true&reloadOnChange=true&envId=env-id').concat('')}"
        );

        assertThat(read.path()).contains("/gravitee/credential.cred-1.token:value?envId=env-id').concat('");
    }
}
