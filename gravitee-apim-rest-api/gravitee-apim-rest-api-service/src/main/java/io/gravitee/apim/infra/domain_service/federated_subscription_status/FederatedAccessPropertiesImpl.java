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
package io.gravitee.apim.infra.domain_service.federated_subscription_status;

import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class FederatedAccessPropertiesImpl implements FederatedAccessProperties {

    private final Duration approvalWaitBound;
    private final Duration closeRequestWindow;
    private final Duration heldApprovalNotice;
    private final Duration failedApprovalMargin;

    public FederatedAccessPropertiesImpl(
        @Value("${integration.providerAccess.approvalWaitBoundMinutes:15}") long approvalWaitBoundMinutes,
        @Value("${integration.providerAccess.closeRequestWindowMinutes:5}") long closeRequestWindowMinutes,
        @Value("${integration.providerAccess.heldApprovalNoticeHours:24}") long heldApprovalNoticeHours,
        @Value("${integration.providerAccess.failedApprovalMarginMinutes:10}") long failedApprovalMarginMinutes
    ) {
        this.approvalWaitBound = Duration.ofMinutes(approvalWaitBoundMinutes);
        this.closeRequestWindow = Duration.ofMinutes(closeRequestWindowMinutes);
        this.heldApprovalNotice = Duration.ofHours(heldApprovalNoticeHours);
        // A negative margin would end a watch within the reply bound.
        this.failedApprovalMargin = Duration.ofMinutes(Math.max(0, failedApprovalMarginMinutes));
    }

    @Override
    public Duration approvalWaitBound() {
        return approvalWaitBound;
    }

    @Override
    public Duration closeRequestWindow() {
        return closeRequestWindow;
    }

    @Override
    public Duration heldApprovalNotice() {
        return heldApprovalNotice;
    }

    @Override
    public Duration failedApprovalMargin() {
        return failedApprovalMargin;
    }
}
