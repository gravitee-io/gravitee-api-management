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

import io.gravitee.fetcher.api.DestinationForbiddenException;
import io.gravitee.fetcher.api.Fetcher;
import io.gravitee.fetcher.api.FetcherConfiguration;
import io.gravitee.fetcher.api.FetcherException;
import io.gravitee.fetcher.api.FilesFetcher;
import io.gravitee.fetcher.api.Resource;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;

/**
 * A fetcher that checks its destination each time it is about to connect, never when it is built: a fetcher is also
 * built to read a page source, and a stored page whose source is no longer allowed must stay readable.
 * <p>
 * The configuration is checked as the fetcher holds it at the time of the call, so a change made to it after it was
 * built, such as the file path set for each file of a directory import, is checked too.
 */
public class SafeFetcher implements Fetcher {

    private final Fetcher delegate;
    private final FetcherDestinationPolicy policy;

    private SafeFetcher(Fetcher delegate, FetcherDestinationPolicy policy) {
        this.delegate = delegate;
        this.policy = policy;
    }

    public static Fetcher wrap(Fetcher fetcher, FetcherDestinationPolicy policy) {
        return fetcher instanceof FilesFetcher filesFetcher ? new SafeFilesFetcher(filesFetcher, policy) : new SafeFetcher(fetcher, policy);
    }

    @Override
    public Resource fetch() throws FetcherException {
        checkDestination();
        try {
            return delegate.fetch();
        } catch (DestinationForbiddenException e) {
            throw new UrlForbiddenException();
        }
    }

    @Override
    public FetcherConfiguration getConfiguration() {
        return delegate.getConfiguration();
    }

    void checkDestination() {
        policy.checkAllowed(delegate.getConfiguration());
    }

    private static final class SafeFilesFetcher extends SafeFetcher implements FilesFetcher {

        private final FilesFetcher filesDelegate;

        private SafeFilesFetcher(FilesFetcher filesDelegate, FetcherDestinationPolicy policy) {
            super(filesDelegate, policy);
            this.filesDelegate = filesDelegate;
        }

        @Override
        public String[] files() throws FetcherException {
            checkDestination();
            try {
                return filesDelegate.files();
            } catch (DestinationForbiddenException e) {
                throw new UrlForbiddenException();
            }
        }
    }
}
