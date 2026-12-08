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
package io.gravitee.apim.core.logs_engine.model;

public enum FilterName {
    API,
    APPLICATION,
    ENTRYPOINT,
    PLAN,
    HTTP_METHOD,
    HTTP_STATUS,
    HTTP_STATUS_CODE_GROUP,
    MCP_METHOD,
    TRANSACTION_ID,
    REQUEST_ID,
    URI,
    RESPONSE_TIME,
    ERROR_KEY,
    NATIVE_CLIENT_ID,
    NATIVE_CLIENT_SOFTWARE_NAME,
    NATIVE_CLIENT_SOFTWARE_VERSION,
    NATIVE_PRINCIPAL,
    API_PRODUCT,
    API_TYPE,
    PAYLOAD,
    TENANT,
}
