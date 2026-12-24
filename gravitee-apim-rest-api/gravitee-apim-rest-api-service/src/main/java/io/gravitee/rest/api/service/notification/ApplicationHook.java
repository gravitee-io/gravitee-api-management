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
package io.gravitee.rest.api.service.notification;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public enum ApplicationHook implements Hook {
    SUBSCRIPTION_NEW("New Subscription", "Triggered when a Subscription is created.", "SUBSCRIPTION"),
    SUBSCRIPTION_ACCEPTED("Subscription Accepted", "Triggered when a Subscription is accepted.", "SUBSCRIPTION"),
    SUBSCRIPTION_CLOSED("Subscription Closed", "Triggered when a Subscription is closed.", "SUBSCRIPTION"),
    SUBSCRIPTION_PAUSED("Subscription Paused", "Triggered when a Subscription is paused.", "SUBSCRIPTION"),
    SUBSCRIPTION_RESUMED("Subscription Resumed", "Triggered when a Subscription is resumed.", "SUBSCRIPTION"),
    SUBSCRIPTION_REJECTED("Subscription Rejected", "Triggered when a Subscription is rejected.", "SUBSCRIPTION"),
    FEDERATED_EXPIRY_CLOSE_REFUSED(
        "Close of an expired federated subscription refused",
        "Triggered when a federated subscription reached its end date and the provider side did not confirm the close.",
        "SUBSCRIPTION"
    ),
    FEDERATED_MTLS_APPROVAL_HELD(
        "Federated mTLS approval held",
        "Triggered when the approval of a federated mTLS subscription has been held for long because certificate-only access is not confirmed.",
        "SUBSCRIPTION"
    ),
    SUBSCRIPTION_TRANSFERRED("Subscription Transferred", "Triggered when a Subscription is transferred.", "SUBSCRIPTION"),
    SUBSCRIPTION_FAILED("Subscription Failed", "Triggered when a Subscription fails.", "SUBSCRIPTION"),
    NEW_SUPPORT_TICKET("New Support Ticket", "Triggered when a new support ticket is created", "SUPPORT"),
    CSR_UPLOAD("CSR Upload", "Triggered when a CSR is uploaded for an application.", "CERTIFICATE", false),
    CERTIFICATE_UPLOADED("Certificate Uploaded", "Triggered when a client certificate is added to the application.", "CERTIFICATE", false),
    CERTIFICATE_EXPIRY("Certificate Expiry", "Triggered when a client certificate is about to expire.", "CERTIFICATE", false);

    private String label;
    private String description;
    private String category;
    private final boolean includedInDefaultMailSubscription;

    ApplicationHook(String label, String description, String category) {
        this(label, description, category, true);
    }

    ApplicationHook(String label, String description, String category, boolean includedInDefaultMailSubscription) {
        this.label = label;
        this.description = description;
        this.category = category;
        this.includedInDefaultMailSubscription = includedInDefaultMailSubscription;
    }

    @Override
    public String getLabel() {
        return label;
    }

    @Override
    public String getDescription() {
        return description;
    }

    @Override
    public String getCategory() {
        return category;
    }

    @Override
    public HookScope getScope() {
        return HookScope.APPLICATION;
    }

    public boolean isIncludedInDefaultMailSubscription() {
        return includedInDefaultMailSubscription;
    }
}
