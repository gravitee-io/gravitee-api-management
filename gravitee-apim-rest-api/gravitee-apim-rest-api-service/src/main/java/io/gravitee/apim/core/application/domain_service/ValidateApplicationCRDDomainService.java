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
package io.gravitee.apim.core.application.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.application.model.crd.ApplicationCRDSpec;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.member.domain_service.CRDMembersDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.model.MembershipReferenceType;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.util.ArrayList;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DomainService
@RequiredArgsConstructor
public class ValidateApplicationCRDDomainService implements Validator<ValidateApplicationCRDDomainService.Input> {

    public record Input(AuditInfo auditInfo, ApplicationCRDSpec spec) implements Validator.Input {}

    private final ValidateGroupsDomainService groupsValidator;

    private final ValidateCRDMembersDomainService membersValidator;

    private final ValidateApplicationSettingsDomainService settingsValidator;

    private final ValidateApplicationMetadataDomainService metadataValidator;

    private final ValidateApplicationImagesDomainService imagesValidator;

    private final ApplicationCrudService applicationCrudService;

    private final CRDMembersDomainService membersDomainService;

    @Override
    public Result<ValidateApplicationCRDDomainService.Input> validateAndSanitize(ValidateApplicationCRDDomainService.Input input) {
        var errors = new ArrayList<Error>();
        var sanitizedBuilder = input.spec().toBuilder();

        if (input.spec.getId() == null && input.spec.getHrid() == null) {
            errors.add(Error.severe("when no hrid is set in the payload an ID should be passed to identify the resource"));
            return Result.ofErrors(errors);
        }

        if (input.spec.getId() == null) {
            sanitizedBuilder.id(input.spec.targetId(input.auditInfo));
        } else {
            sanitizedBuilder.hrid(input.spec.getId());
        }

        // The import updates only an application of the environment and creates any other: only that one's stored state is checked
        var requestedId = sanitizedBuilder.build().getId();
        var application = findApplication(requestedId, input.auditInfo().environmentId());
        var applicationId = application.map(BaseApplicationEntity::getId).orElse(null);
        if (application.isEmpty() && isUsed(requestedId)) {
            // The import would create the application with that id, which the repository refuses
            errors.add(Error.severe("Application id [%s] cannot be used.", requestedId));
        }

        groupsValidator
            .validateAndSanitize(
                new ValidateGroupsDomainService.Input(
                    input.auditInfo.environmentId(),
                    input.spec().getGroups(),
                    null,
                    null,
                    Group.GroupEvent.APPLICATION_CREATE,
                    true
                )
            )
            .peek(sanitized -> sanitizedBuilder.groups(sanitized.groups()), errors::addAll);

        membersValidator
            .validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(input.auditInfo, MembershipReferenceType.APPLICATION, input.spec.getMembers())
            )
            .peek(sanitized -> sanitizedBuilder.members(sanitized.members()), errors::addAll);

        settingsValidator
            .validateAndSanitize(
                new ValidateApplicationSettingsDomainService.Input(input.auditInfo, applicationId, input.spec.getSettings())
            )
            .peek(sanitized -> sanitizedBuilder.settings(sanitized.settings()), errors::addAll);

        metadataValidator
            .validateAndSanitize(
                new ValidateApplicationMetadataDomainService.Input(input.auditInfo(), applicationId, input.spec().getMetadata())
            )
            .errors()
            .ifPresent(errors::addAll);

        imagesValidator
            .validateAndSanitize(new ValidateApplicationImagesDomainService.Input(input.spec().getPicture(), input.spec().getBackground()))
            .errors()
            .ifPresent(errors::addAll);

        var sanitizedSpec = sanitizedBuilder.build();
        // Checked here, after the members are sanitized, so a dry run refuses what the import would refuse
        application.ifPresent(existing ->
            membersDomainService.checkApplicationMembersUpdate(input.auditInfo(), existing.getId(), sanitizedSpec.getMembers())
        );

        return Validator.Result.ofBoth(new Input(input.auditInfo(), sanitizedSpec), errors);
    }

    private boolean isUsed(String applicationId) {
        return findApplication(applicationId, null).isPresent();
    }

    private Optional<BaseApplicationEntity> findApplication(String applicationId, String environmentId) {
        if (applicationId == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(applicationCrudService.findById(applicationId, environmentId));
        } catch (ApplicationNotFoundException e) {
            return Optional.empty();
        }
    }
}
