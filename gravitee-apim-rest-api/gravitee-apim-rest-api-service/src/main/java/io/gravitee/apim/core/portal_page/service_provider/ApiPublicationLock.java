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
package io.gravitee.apim.core.portal_page.service_provider;

import io.gravitee.apim.core.portal_page.exception.ApiPublicationInProgressException;
import java.util.function.Supplier;

/**
 * Serializes the changes to where an API is published. Which portals list the API decides whether its documentation,
 * shared by all of them, is published: a change reads the listings, then writes them and the documentation, and two
 * such changes on the same API must not interleave.
 */
public interface ApiPublicationLock {
    /**
     * Runs {@code action} while no other publication change of the API runs, on any Management API instance.
     *
     * @throws ApiPublicationInProgressException when another change keeps the API locked for too long; the action
     *     has not run.
     */
    <T> T runExclusively(String environmentId, String apiId, Supplier<T> action);

    default void runExclusively(String environmentId, String apiId, Runnable action) {
        runExclusively(environmentId, apiId, () -> {
            action.run();
            return null;
        });
    }
}
