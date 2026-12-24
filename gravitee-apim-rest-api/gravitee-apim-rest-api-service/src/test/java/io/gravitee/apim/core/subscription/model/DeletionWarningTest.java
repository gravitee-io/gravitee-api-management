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
package io.gravitee.apim.core.subscription.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class DeletionWarningTest {

    @Test
    void should_keep_the_accesses_to_remove_of_both_warnings_once() {
        var first = new FederatedAccessRequest("sub-1", "registration-1", "access-1", true);
        var second = new FederatedAccessRequest("sub-2", null, null, false);

        var merged = new DeletionWarning(List.of("vpn-b"), true, List.of(first)).and(
            new DeletionWarning(List.of("vpn-a"), true, List.of(first, second))
        );
        var onlyFirst = new DeletionWarning(List.of(), true, List.of(first)).and(DeletionWarning.NONE);

        assertThat(merged).isEqualTo(new DeletionWarning(List.of("vpn-a", "vpn-b"), true, List.of(first, second)));
        assertThat(onlyFirst.accessRequestsToRemove()).containsExactly(first);
    }
}
