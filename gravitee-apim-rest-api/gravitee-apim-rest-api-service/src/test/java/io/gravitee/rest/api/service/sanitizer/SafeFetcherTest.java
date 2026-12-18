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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.fetcher.api.DestinationForbiddenException;
import io.gravitee.fetcher.api.Fetcher;
import io.gravitee.fetcher.api.FetcherConfiguration;
import io.gravitee.fetcher.api.FetcherException;
import io.gravitee.fetcher.api.FilesFetcher;
import io.gravitee.fetcher.api.Resource;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import java.util.List;
import org.junit.jupiter.api.Test;

class SafeFetcherTest {

    private static final FetcherDestinationPolicy PRIVATE_FORBIDDEN = new FetcherDestinationPolicy(List.of(), false);

    @Test
    void should_not_check_the_destination_when_wrapping() {
        var delegate = new RecordingFetcher("http://127.0.0.1:18083");

        var fetcher = SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN);

        assertThat(fetcher.getConfiguration()).isSameAs(delegate.configuration);
    }

    @Test
    void should_refuse_to_fetch_from_a_forbidden_destination() {
        var delegate = new RecordingFetcher("http://127.0.0.1:18083");

        assertThatThrownBy(() -> SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN).fetch()).isInstanceOf(UrlForbiddenException.class);
        assertThat(delegate.calls).isZero();
    }

    @Test
    void should_fetch_from_an_allowed_destination() throws Exception {
        var delegate = new RecordingFetcher("https://203.0.113.10/docs");

        SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN).fetch();

        assertThat(delegate.calls).isEqualTo(1);
    }

    @Test
    void should_refuse_to_list_files_from_a_forbidden_destination() {
        var delegate = new RecordingFilesFetcher("http://127.0.0.1:18083");

        var fetcher = SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN);

        assertThat(fetcher).isInstanceOf(FilesFetcher.class);
        assertThatThrownBy(() -> ((FilesFetcher) fetcher).files()).isInstanceOf(UrlForbiddenException.class);
        assertThat(delegate.calls).isZero();
    }

    @Test
    void should_check_the_configuration_as_it_is_when_fetching() throws Exception {
        var delegate = new RecordingFetcher("https://203.0.113.10/docs");
        var fetcher = SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN);
        fetcher.fetch();

        delegate.configuration.url = "http://127.0.0.1:18083";

        assertThatThrownBy(fetcher::fetch).isInstanceOf(UrlForbiddenException.class);
    }

    @Test
    void should_not_offer_files_when_the_fetcher_has_none() {
        assertThat(SafeFetcher.wrap(new RecordingFetcher("https://203.0.113.10"), PRIVATE_FORBIDDEN)).isNotInstanceOf(FilesFetcher.class);
    }

    @Test
    void should_report_a_destination_the_fetcher_refused_like_one_refused_before_fetching() {
        var delegate = new RecordingFetcher("https://203.0.113.10/docs") {
            @Override
            public Resource fetch() throws FetcherException {
                throw new DestinationForbiddenException("A redirect target is not allowed", null);
            }
        };

        assertThatThrownBy(() -> SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN).fetch()).isInstanceOf(UrlForbiddenException.class);
    }

    @Test
    void should_report_a_destination_refused_while_listing_files_like_one_refused_before_fetching() {
        var delegate = new RecordingFilesFetcher("https://203.0.113.10/docs") {
            @Override
            public String[] files() throws FetcherException {
                throw new DestinationForbiddenException("A redirect target is not allowed", null);
            }
        };

        assertThatThrownBy(() -> ((FilesFetcher) SafeFetcher.wrap(delegate, PRIVATE_FORBIDDEN)).files()).isInstanceOf(
            UrlForbiddenException.class
        );
    }

    public static class UrlConfiguration implements FetcherConfiguration {

        public String url;

        UrlConfiguration(String url) {
            this.url = url;
        }
    }

    private static class RecordingFetcher implements Fetcher {

        final UrlConfiguration configuration;
        int calls;

        RecordingFetcher(String url) {
            this.configuration = new UrlConfiguration(url);
        }

        @Override
        public Resource fetch() throws FetcherException {
            calls++;
            return new Resource();
        }

        @Override
        public FetcherConfiguration getConfiguration() {
            return configuration;
        }
    }

    private static class RecordingFilesFetcher extends RecordingFetcher implements FilesFetcher {

        RecordingFilesFetcher(String url) {
            super(url);
        }

        @Override
        public String[] files() throws FetcherException {
            calls++;
            return new String[0];
        }
    }
}
