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
package io.gravitee.apim.core.notification.model.hook;

public enum HookContextEntry {
    API_ID,
    API_PRODUCT_ID,
    APPLICATION_ID,
    PLAN_ID,
    SUBSCRIPTION_ID,
    API_KEY,
    OWNER,
    INTEGRATION_ID,
    USER_ID,
    CLIENT_CERTIFICATE_ID,
    CLIENT_CERTIFICATE_REQUEST_ID,
    /** The full error a federation agent returned; only on API owner notifications. */
    INTEGRATION_ERROR,
    /** The status the provider reported for the access of a federated subscription. */
    PROVIDER_ACCESS_STATUS,
    /** The provider's message for that status, already truncated and without control characters. */
    PROVIDER_ACCESS_MESSAGE,
    PROVIDER_REGISTRATION_ID,
    PROVIDER_ACCESS_REQUEST_ID,
    /** Why mTLS is held on the provider product of a federated API. */
    CERTIFICATE_ONLY_HOLD_REASON,
    /** The kinds of issue that hold mTLS on that product, comma-separated: the notice gives the remedy of each. */
    CERTIFICATE_ONLY_HOLD_ISSUES,
    /** Why the close of an expired federated subscription was refused. */
    CLOSE_REFUSAL_REASON,
    MESSAGING_SERVICE_ID,
}
