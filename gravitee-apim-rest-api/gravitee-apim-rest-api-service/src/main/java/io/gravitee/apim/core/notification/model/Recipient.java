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
package io.gravitee.apim.core.notification.model;

public record Recipient(String type, String value) {
    /** The type {@code NotifierServiceImpl} emails a caller-given recipient for. */
    public static final String EMAIL_TYPE = "EMAIL";
    /** The type {@code NotifierServiceImpl} sends a portal notification to, the value being a user id. */
    public static final String PORTAL_USER_TYPE = "PORTAL_USER";

    public static Recipient email(String address) {
        return new Recipient(EMAIL_TYPE, address);
    }

    public static Recipient portalUser(String userId) {
        return new Recipient(PORTAL_USER_TYPE, userId);
    }
}
