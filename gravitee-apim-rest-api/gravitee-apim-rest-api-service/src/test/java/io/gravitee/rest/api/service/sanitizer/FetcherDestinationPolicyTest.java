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
package io.gravitee.rest.api.service.sanitizer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.fetcher.api.DestinationForbiddenException;
import io.gravitee.fetcher.api.FetcherException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Addresses are IP literals, or host names resolved by a stub, so that no test depends on name resolution.
 */
class FetcherDestinationPolicyTest {

    private static final String PUBLIC_URL = "https://203.0.113.10/docs";
    private static final String LOOPBACK_URL = "http://127.0.0.1:18083/management";

    private static final FetcherDestinationPolicy PRIVATE_FORBIDDEN = new FetcherDestinationPolicy(List.of(), false);
    private static final FetcherDestinationPolicy PRIVATE_ALLOWED = new FetcherDestinationPolicy(List.of(), true);

    private static JsonNode configuration(String json) throws Exception {
        return new ObjectMapper().readTree(json);
    }

    private static JsonNode configurationWith(String field, String value) throws Exception {
        return configuration("{\"%s\":\"%s\",\"branchOrTag\":\"main\"}".formatted(field, value));
    }

    @Nested
    class Resolution {

        @ParameterizedTest
        @ValueSource(
            strings = {
                LOOPBACK_URL,
                "http://10.0.0.1/docs",
                "http://169.254.169.254/latest/meta-data",
                "http://0.0.0.0:8083",
                "http://[::1]:8083",
                "http://224.0.0.1",
            }
        )
        void should_refuse_a_page_source_url_resolving_to_a_non_public_address(String address) {
            assertThatThrownBy(() -> PRIVATE_FORBIDDEN.checkAllowed(configurationWith("url", address))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @Test
        void should_accept_a_public_address() {
            assertThatCode(() -> PRIVATE_FORBIDDEN.checkAllowed(configurationWith("url", PUBLIC_URL))).doesNotThrowAnyException();
        }

        @Test
        void should_accept_a_private_address_when_the_administrator_allows_them() {
            assertThatCode(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("url", LOOPBACK_URL))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_a_host_name_with_one_public_and_one_private_address() {
            var policy = privateForbiddenResolving("docs.example", "203.0.113.10", "10.0.0.1");

            assertThatThrownBy(() -> policy.checkAllowed(configurationWith("url", "https://docs.example/a.md"))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @Test
        void should_accept_a_host_name_whose_addresses_are_all_public() {
            var policy = privateForbiddenResolving("docs.example", "203.0.113.10", "203.0.113.11");

            assertThatCode(() -> policy.checkAllowed(configurationWith("url", "https://docs.example/a.md"))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_a_host_name_that_does_not_resolve_when_private_addresses_are_forbidden() {
            var policy = new FetcherDestinationPolicy(List.of(), false, host -> {
                throw new UnknownHostException(host);
            });

            assertThatThrownBy(() -> policy.checkAllowed(configurationWith("url", "https://unresolvable.invalid/docs"))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @Test
        void should_resolve_a_host_name_with_an_underscore() {
            var policy = privateForbiddenResolving("docs_server", "10.0.0.1");

            assertThatThrownBy(() -> policy.checkAllowed(configurationWith("url", "http://docs_server:8080/a.md"))).isInstanceOf(
                UrlForbiddenException.class
            );
        }
    }

    private static InetAddress[] failOnLookup(String host) {
        throw new AssertionError("No lookup expected for " + host);
    }

    private static FetcherDestinationPolicy privateForbiddenResolving(String name, String... addresses) {
        return new FetcherDestinationPolicy(List.of(), false, host -> {
            if (!host.equals(name)) {
                throw new UnknownHostException(host);
            }
            var resolved = new InetAddress[addresses.length];
            for (int i = 0; i < addresses.length; i++) {
                resolved[i] = InetAddress.getByAddress(name, InetAddress.getByName(addresses[i]).getAddress());
            }
            return resolved;
        });
    }

    /** What a fetcher plugin asks before it connects: the configured URL or a redirect target. */
    @Nested
    class DestinationResolution {

        @Test
        void should_return_the_address_it_checked() throws Exception {
            var policy = privateForbiddenResolving("bitbucket.example", "203.0.113.10");

            assertThat(policy.resolve(URI.create("https://bitbucket.example/2.0/repositories")).getHostAddress()).isEqualTo("203.0.113.10");
        }

        @Test
        void should_resolve_the_host_only_once() throws Exception {
            var resolutions = new AtomicInteger();
            var policy = new FetcherDestinationPolicy(List.of(), false, host -> {
                resolutions.incrementAndGet();
                return new InetAddress[] { InetAddress.getByAddress(host, new byte[] { (byte) 203, 0, 113, 10 }) };
            });

            policy.resolve(URI.create("https://bitbucket.example/2.0"));

            assertThat(resolutions).hasValue(1);
        }

        @Test
        void should_refuse_a_host_with_one_public_and_one_private_address() {
            var policy = privateForbiddenResolving("bitbucket.example", "203.0.113.10", "10.0.0.1");

            assertThatThrownBy(() -> policy.resolve(URI.create("https://bitbucket.example/2.0"))).isInstanceOf(
                DestinationForbiddenException.class
            );
        }

        @Test
        void should_return_a_private_address_when_the_administrator_allows_them() throws Exception {
            assertThat(PRIVATE_ALLOWED.resolve(URI.create(LOOPBACK_URL)).isLoopbackAddress()).isTrue();
        }

        @Test
        void should_refuse_a_destination_outside_the_whitelist_even_when_private_is_allowed() {
            var policy = new FetcherDestinationPolicy(List.of("https://docs.allowed.example/"), true);

            assertThatThrownBy(() -> policy.resolve(URI.create(LOOPBACK_URL))).isInstanceOf(DestinationForbiddenException.class);
        }

        @Test
        void should_return_the_address_of_a_whitelisted_destination() throws Exception {
            var policy = new FetcherDestinationPolicy(List.of("http://127.0.0.1:18083/"), false);

            assertThat(policy.resolve(URI.create(LOOPBACK_URL)).isLoopbackAddress()).isTrue();
        }

        @ParameterizedTest
        @ValueSource(strings = { "file:///etc/passwd", "ftp://203.0.113.10/docs", "http:/docs" })
        void should_refuse_a_destination_that_is_not_a_network_location(String destination) {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.resolve(URI.create(destination))).isInstanceOf(DestinationForbiddenException.class);
        }

        @Test
        void should_check_a_destination_without_resolving_it_when_private_addresses_are_allowed() {
            var policy = new FetcherDestinationPolicy(List.of(), true, FetcherDestinationPolicyTest::failOnLookup);

            assertThatCode(() -> policy.check(URI.create("https://bitbucket.example/2.0"))).doesNotThrowAnyException();
        }

        @Test
        void should_check_a_whitelisted_destination_without_resolving_it() {
            var policy = new FetcherDestinationPolicy(
                List.of("https://bitbucket.example/"),
                false,
                FetcherDestinationPolicyTest::failOnLookup
            );

            assertThatCode(() -> policy.check(URI.create("https://bitbucket.example/2.0"))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_on_check_a_destination_outside_the_whitelist() {
            var policy = new FetcherDestinationPolicy(List.of("https://bitbucket.example/"), true);

            assertThatThrownBy(() -> policy.check(URI.create(LOOPBACK_URL))).isInstanceOf(DestinationForbiddenException.class);
        }

        @Test
        void should_refuse_on_check_a_host_with_a_private_address_when_private_addresses_are_forbidden() {
            var policy = privateForbiddenResolving("bitbucket.example", "203.0.113.10", "10.0.0.1");

            assertThatThrownBy(() -> policy.check(URI.create("https://bitbucket.example/2.0"))).isInstanceOf(
                DestinationForbiddenException.class
            );
        }

        @Test
        void should_refuse_on_check_a_destination_that_is_not_a_network_location() {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.check(URI.create("file:///etc/passwd"))).isInstanceOf(
                DestinationForbiddenException.class
            );
        }

        @Test
        void should_fail_without_refusing_when_the_host_does_not_resolve() {
            var policy = new FetcherDestinationPolicy(List.of(), true, host -> {
                throw new UnknownHostException(host);
            });

            assertThatThrownBy(() -> policy.resolve(URI.create("https://unresolvable.invalid/docs")))
                .isInstanceOf(FetcherException.class)
                .isNotInstanceOf(DestinationForbiddenException.class);
        }
    }

    @Nested
    class SchemeAndHost {

        @ParameterizedTest
        @ValueSource(
            strings = {
                "file:///etc/passwd",
                "file:/etc/passwd",
                "ftp://203.0.113.10/docs",
                "jar:https://203.0.113.10/a.jar!/",
                "/var/lib/repo.git",
                "../repo.git",
                "~/repo.git",
                "//203.0.113.10/docs",
                "http:///docs",
                "http:/203.0.113.10/docs",
                "https://203.0.113.10%0D%0AHost:%20evil/docs",
            }
        )
        void should_refuse_an_address_that_is_not_a_network_location(String address) {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("repository", address))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { "ssh://git@203.0.113.10/org/repo.git", "git@203.0.113.10:org/repo.git", "git://203.0.113.10/repo.git" })
        void should_accept_a_git_network_address(String address) {
            assertThatCode(() -> PRIVATE_FORBIDDEN.checkAllowed(configurationWith("repository", address))).doesNotThrowAnyException();
        }

        @ParameterizedTest
        @ValueSource(strings = { "ssh://git@10.0.0.1/org/repo.git", "git@127.0.0.1:org/repo.git", "10.0.0.1:docs.git" })
        void should_refuse_a_git_network_address_resolving_to_a_private_address(String address) {
            assertThatThrownBy(() -> PRIVATE_FORBIDDEN.checkAllowed(configurationWith("repository", address))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { "http://docs_server:8080/a.md", "ssh://git@docs_server/org/repo.git", "git@docs_server:org/repo.git" })
        void should_accept_a_host_name_with_an_underscore(String address) {
            assertThatCode(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("url", address))).doesNotThrowAnyException();
        }

        /**
         * The GitHub and Bitbucket fetchers put a repository name where the git fetcher puts an address.
         */
        @ParameterizedTest
        @ValueSource(strings = { "githubUrl", "bitbucketUrl" })
        void should_accept_a_repository_name_next_to_the_hosting_service_url(String serviceField) {
            for (var name : List.of("gravitee-api-management", "my_repo.v2", ".github")) {
                assertThatCode(() ->
                    PRIVATE_FORBIDDEN.checkAllowed(
                        configuration("{\"%s\":\"%s\",\"repository\":\"%s\"}".formatted(serviceField, PUBLIC_URL, name))
                    )
                ).doesNotThrowAnyException();
            }
        }

        @ParameterizedTest
        @ValueSource(strings = { "docs", ".git", "my_repo.v2" })
        void should_refuse_a_bare_name_as_the_address_of_a_git_source(String name) {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("repository", name))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { ".", ".." })
        void should_refuse_a_repository_that_names_the_current_or_parent_directory(String name) {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("repository", name))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @Test
        void should_refuse_a_url_field_that_holds_no_url() {
            assertThatThrownBy(() -> PRIVATE_ALLOWED.checkAllowed(configurationWith("url", "localhost"))).isInstanceOf(
                UrlForbiddenException.class
            );
        }
    }

    @Nested
    class AddressFields {

        @Test
        void should_validate_every_address_field_not_only_the_first() {
            assertThatThrownBy(() ->
                PRIVATE_FORBIDDEN.checkAllowed(
                    configuration("{\"repository\":\"%s\",\"bitbucketUrl\":\"%s\"}".formatted(PUBLIC_URL, LOOPBACK_URL))
                )
            ).isInstanceOf(UrlForbiddenException.class);
        }

        @Test
        void should_validate_a_url_held_by_a_field_with_any_name() {
            assertThatThrownBy(() -> PRIVATE_FORBIDDEN.checkAllowed(configurationWith("endpoint", LOOPBACK_URL))).isInstanceOf(
                UrlForbiddenException.class
            );
        }

        @Test
        void should_ignore_fields_that_hold_no_address() throws Exception {
            var configuration = configuration(
                "{\"githubUrl\":\"%s\",\"owner\":\"gravitee-io\",\"repository\":\"docs\",\"filepath\":\"/a.md\",\"autoFetch\":true}".formatted(
                    PUBLIC_URL
                )
            );

            assertThatCode(() -> PRIVATE_FORBIDDEN.checkAllowed(configuration)).doesNotThrowAnyException();
        }
    }

    @Nested
    class Whitelist {

        @Test
        void should_apply_the_import_whitelist_even_when_private_is_allowed() {
            var policy = new FetcherDestinationPolicy(List.of("https://docs.allowed.example/"), true);

            assertThatThrownBy(() -> policy.checkAllowed(configurationWith("url", LOOPBACK_URL))).isInstanceOf(UrlForbiddenException.class);
        }

        @Test
        void should_not_hold_the_edit_link_shown_to_readers_to_the_whitelist() throws Exception {
            var policy = new FetcherDestinationPolicy(List.of("https://api.github.com/"), false);
            var configuration = configuration(
                "{\"githubUrl\":\"https://api.github.com/\",\"repository\":\"docs\",\"editLink\":\"https://github.com/o/docs/blob/main/a.md\"}"
            );

            assertThatCode(() -> policy.checkAllowed(configuration)).doesNotThrowAnyException();
        }

        @Test
        void should_accept_a_host_name_with_an_underscore_inside_the_whitelist() {
            var policy = new FetcherDestinationPolicy(List.of("http://docs_server:8080/"), false);

            assertThatCode(() -> policy.checkAllowed(configurationWith("url", "http://docs_server:8080/a.md"))).doesNotThrowAnyException();
        }

        @Test
        void should_accept_an_address_inside_the_whitelist() {
            var policy = new FetcherDestinationPolicy(List.of("https://docs.allowed.example/"), true);

            assertThatCode(() ->
                policy.checkAllowed(configurationWith("url", "https://docs.allowed.example/guide.md"))
            ).doesNotThrowAnyException();
        }

        @Test
        void should_still_refuse_a_non_network_scheme_inside_the_whitelist() {
            var policy = new FetcherDestinationPolicy(List.of("file:///"), false);

            assertThatThrownBy(() -> policy.checkAllowed(configurationWith("url", "file:///etc/passwd"))).isInstanceOf(
                UrlForbiddenException.class
            );
        }
    }
}
