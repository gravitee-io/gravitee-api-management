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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.apache.commons.text.RandomStringGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
public class UrlSanitizerUtilsTest {

    @Test
    public void is_url_returns_true_for_http_url() {
        assertTrue(UrlSanitizerUtils.isUrl("https://www.gravitee.io/spec.wsdl"));
    }

    @Test
    public void is_url_returns_false_for_inline_content() {
        assertFalse(UrlSanitizerUtils.isUrl("<definitions xmlns=\"http://schemas.xmlsoap.org/wsdl/\"/>"));
    }

    @Test
    public void checkAllowed_allowPrivate() {
        UrlSanitizerUtils.checkAllowed("http://localhost:8080", Collections.emptyList(), true);
    }

    @Test
    public void checkAllowed_disallowPrivate() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed("http://localhost:8080", Collections.emptyList(), false)
        );
    }

    @Test
    public void checkAllowed_whitelisted() {
        UrlSanitizerUtils.checkAllowed("http://localhost:8080/test", Collections.singletonList("http://localhost:8080"), false);
    }

    @Test
    public void checkAllowed_public() {
        UrlSanitizerUtils.checkAllowed("https://www.gravitee.io/", Collections.emptyList(), false);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    public void checkAllowed_rejects_a_null_or_blank_url(String url) {
        assertThrows(InvalidDataException.class, () -> UrlSanitizerUtils.checkAllowed(url, Collections.emptyList(), false));
    }

    @Test
    public void checkAllowed_refuses_a_url_whose_connection_host_is_missing() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed("http://docs_server:8080/hooks", Collections.emptyList(), true)
        );
    }

    @Test
    public void checkAllowed_refuses_a_relative_url() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed("/reset", Collections.singletonList("https://portal.example.com"), true)
        );
    }

    @Test
    public void checkAllowed_refuses_a_whitelisted_url_whose_connection_host_is_missing() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed("http://docs_server:8080/hooks", Collections.singletonList("http://docs_server:8080"), true)
        );
    }

    @Test
    public void isPrivate_rejects_a_url_whose_connection_host_is_missing() {
        assertThrows(InvalidDataException.class, () -> UrlSanitizerUtils.isPrivate("http://docs_server:8080"));
    }

    @Test
    public void checkAllowed_invalidUrl() {
        RandomStringGenerator generator = new RandomStringGenerator.Builder().withinRange('a', 'z').build();
        assertThrows(InvalidDataException.class, () ->
            UrlSanitizerUtils.checkAllowed("https://invalid-url.not-exist" + generator.generate(5), Collections.emptyList(), false)
        );
    }

    @Test
    public void checkAllowed_notWhitelisted() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed("https://www.gravitee.io/", Collections.singletonList("http://localhost:8080"), false)
        );
    }

    @Test
    public void isPrivate() {
        String[] privateUrls = new String[] {
            "http://localhost:8080",
            "http://127.0.0.1",
            "http://192.168.0.1",
            "http://[::1]:8080",
            "http://[0:0:0:0:0:0:0:1]:8080",
            "http://10.0.2.3:8080",
            "http://169.254.1.2",
            "https://169.254.1.2:443",
            "http://172.31.1.2:443",
            "http://[fd8a:c424:312e:b006:cec8:ecf2:6cde:3c45]",
            "http://[fd8a:c424:312e:b006:cec8:ecf2:6cde:3c45]:8080",
            "http://[fc8a:c424:312e:b006:cec8:ecf2:6cde:3c45]",
            "http://[fe8a:c424:312e:b006:cec8:ecf2:6cde:3c45]",
            "http://[ff8a:c424:312e:b006:cec8:ecf2:6cde:3c45]",
        };

        for (String url : privateUrls) {
            assertTrue(UrlSanitizerUtils.isPrivate(url));
        }
    }

    @Test
    public void isNotPrivate() {
        assertFalse(UrlSanitizerUtils.isPrivate("https://www.gravitee.io/"));
    }

    @Test
    public void isPrivate_when_the_public_resolver_sees_a_loopback_host() {
        assertTrue(UrlSanitizerUtils.isPrivate("http://localhost/"));
    }

    @Test
    public void public_isPrivate_uses_every_address_from_the_system_resolver() throws Exception {
        Path hosts = Files.createTempFile("url-sanitizer-hosts", ".txt");
        Files.writeString(hosts, "203.0.113.10 mixed-resolver.test\n127.0.0.1 mixed-resolver.test\n");
        try {
            Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djdk.net.hosts.file=" + hosts.toAbsolutePath(),
                "-cp",
                System.getProperty("java.class.path"),
                UrlSanitizerResolverProbe.class.getName()
            )
                .redirectErrorStream(true)
                .start();
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
            }
            assertThat(finished).isTrue();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(process.exitValue()).isZero();
            assertThat(output).contains("addresses=2").contains("private=true");
        } finally {
            Files.deleteIfExists(hosts);
        }
    }

    @Test
    public void isPrivate_when_any_resolved_address_is_private() throws Exception {
        assertTrue(
            UrlSanitizerUtils.isPrivate("https://mixed.example/", host ->
                new InetAddress[] {
                    InetAddress.getByAddress("mixed.example", InetAddress.getByName("203.0.113.10").getAddress()),
                    InetAddress.getByAddress("mixed.example", InetAddress.getByName("127.0.0.1").getAddress()),
                }
            )
        );
    }

    @Test
    public void isNotPrivate_when_every_resolved_address_is_public() throws Exception {
        assertFalse(
            UrlSanitizerUtils.isPrivate("https://public.example/", host ->
                new InetAddress[] {
                    InetAddress.getByAddress("public.example", InetAddress.getByName("203.0.113.10").getAddress()),
                    InetAddress.getByAddress("public.example", InetAddress.getByName("203.0.113.11").getAddress()),
                }
            )
        );
    }

    @Test
    public void UriSyntaxNotValid() {
        assertThrows(UrlForbiddenException.class, () ->
            UrlSanitizerUtils.checkAllowed(
                "http://localhost:8080/user/registration/confirm\"> href=\"http://unsecure.com/token=",
                Collections.emptyList(),
                true
            )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://g.io/%0Drestoftheurl", "https://g.io/%0Arestoftheurl" })
    public void checkUrlForbiddenCharacters(String url) {
        assertThrows(UrlForbiddenException.class, () -> UrlSanitizerUtils.checkAllowed(url, Collections.emptyList(), false));
    }
}
