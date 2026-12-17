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
package io.gravitee.apim.core.integration.use_case;

import static io.gravitee.apim.core.utils.CollectionUtils.stream;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.UpdateFederatedApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateFederatedApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiMetadata;
import io.gravitee.apim.core.api.model.factory.ApiModelFactory;
import io.gravitee.apim.core.async_job.crud_service.AsyncJobCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.PlanAuditEvent;
import io.gravitee.apim.core.documentation.domain_service.ClearIngestedApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.CreateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.HomepageDomainService;
import io.gravitee.apim.core.documentation.domain_service.UpdateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.query_service.PageQueryService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.FederatedPlanNotFoundApiHookContext;
import io.gravitee.apim.core.notification.model.hook.portal.FederatedApisIngestionCompleteHookContext;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.DeletePlanDomainService;
import io.gravitee.apim.core.plan.domain_service.UpdatePlanDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.plan.model.factory.PlanModelFactory;
import io.gravitee.apim.core.sanitizer.HtmlSanitizer;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.DeleteSubscriptionDomainService;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.common.UuidString;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@UseCase
@CustomLog
@RequiredArgsConstructor
public class IngestFederatedApisUseCase {

    private final AsyncJobCrudService asyncJobCrudService;
    private final ApiPrimaryOwnerFactory apiPrimaryOwnerFactory;
    private final ValidateFederatedApiDomainService validateFederatedApi;
    private final ApiCrudService apiCrudService;
    private final PlanCrudService planCrudService;
    private final PageQueryService pageQueryService;
    private final CreateApiDomainService createApiDomainService;
    private final UpdateFederatedApiDomainService updateFederatedApiDomainService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final DeleteSubscriptionDomainService deleteSubscriptionDomainService;
    private final DeletePlanDomainService deletePlanDomainService;
    private final CreatePlanDomainService createPlanDomainService;
    private final UpdatePlanDomainService updatePlanDomainService;
    private final CreateApiDocumentationDomainService createApiDocumentationDomainService;
    private final UpdateApiDocumentationDomainService updateApiDocumentationDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final ApiMetadataDomainService apiMetadataDomainService;
    private final ApiIndexerDomainService apiIndexerDomainService;
    private final HomepageDomainService homepageDomainService;
    private final ClearIngestedApiDocumentationDomainService clearIngestedApiDocumentationDomainService;
    private final IntegrationCrudService integrationCrudService;
    private final HtmlSanitizer htmlSanitizer;
    private final AuditDomainService auditDomainService;

    public Completable execute(Input input) {
        log.info("Ingesting {} federated APIs [jobId={}]", input.apisToIngest().size(), input.ingestJobId);
        var ingestJobId = input.ingestJobId;
        var organizationId = input.organizationId();

        return Maybe.defer(() -> Maybe.fromOptional(asyncJobCrudService.findById(ingestJobId)))
            .subscribeOn(Schedulers.computation())
            .doOnSuccess(job -> {
                var environmentId = job.getEnvironmentId();
                var userId = job.getInitiatorId();
                var auditInfo = new AuditInfo(organizationId, environmentId, new AuditActor(userId, null, null));
                var primaryOwner = apiPrimaryOwnerFactory.createForNewApi(organizationId, environmentId, userId);
                integrationCrudService
                    .findApiIntegrationById(job.getSourceId())
                    .ifPresent(Integration.ApiIntegration::checkCommandsAllowed);

                try (var bulk = apiIndexerDomainService.bulk(auditInfo)) {
                    for (IntegrationApi api : input.apisToIngest) {
                        var integration = integrationCrudService
                            .findApiIntegrationById(job.getSourceId())
                            .orElseThrow(() -> new IllegalStateException("Integration %s not found".formatted(job.getSourceId())));
                        var federatedApi = ApiModelFactory.fromIngestionJob(api, job, integration);

                        apiCrudService
                            .findById(federatedApi.getId())
                            .ifPresentOrElse(
                                existingApi -> updateApi(bulk, federatedApi, api, integration, auditInfo, primaryOwner),
                                () -> createApi(bulk, federatedApi, api, integration, auditInfo, primaryOwner)
                            );
                        List<ApiMetadata> metadata = metadata(api, federatedApi);
                        apiMetadataDomainService.saveApiMetadata(federatedApi.getId(), metadata, bulk.auditInfo());
                    }
                }
                if (input.completed) {
                    asyncJobCrudService.update(job.complete());
                    triggerNotificationDomainService.triggerPortalNotification(
                        organizationId,
                        environmentId,
                        new FederatedApisIngestionCompleteHookContext(job.getSourceId())
                    );
                } else {
                    asyncJobCrudService.delay(job.getId(), TimeProvider.now().plusMinutes(5));
                }
            })
            .ignoreElement();
    }

    private void createApi(
        ApiIndexerDomainService.Bulk bulk,
        Api federatedApi,
        IntegrationApi integrationApi,
        Integration.ApiIntegration integration,
        AuditInfo auditInfo,
        PrimaryOwnerEntity primaryOwner
    ) {
        try {
            createApiDomainService.create(
                federatedApi,
                primaryOwner,
                auditInfo,
                newApi -> validateFederatedApi.validateAndSanitizeForCreation(newApi, primaryOwner),
                bulk.get()
            );

            ingestablePlans(integrationApi, Set.of())
                .map(plan -> PlanModelFactory.fromIntegration(plan, federatedApi))
                .filter(plan -> isOffered(plan, integration))
                .forEach(p -> createPlanDomainService.create(p, List.of(), federatedApi, bulk.auditInfo()));

            var pages = stream(integrationApi.pages())
                .flatMap(page -> buildPage(page, integrationApi, federatedApi.getId()))
                .map(page -> createApiDocumentationDomainService.createPage(page, bulk.auditInfo()))
                .toList();
            pages
                .stream()
                .filter(Page::isHomepage)
                .sorted(Comparator.comparing(Page::getCreatedAt).reversed())
                .map(Page::getId)
                .distinct()
                .findFirst()
                .ifPresent(homepageId -> homepageDomainService.setPreviousHomepageToFalse(federatedApi.getId(), homepageId));
        } catch (Exception e) {
            log.warn("An error occurred while importing api {}", federatedApi, e);
        }
    }

    private void updateApi(
        ApiIndexerDomainService.Bulk bulk,
        Api federatedApi,
        IntegrationApi integrationApi,
        Integration.ApiIntegration integration,
        AuditInfo auditInfo,
        PrimaryOwnerEntity primaryOwner
    ) {
        log.debug("API already ingested [id={}] [name={}], performing update", federatedApi.getId(), federatedApi.getName());
        try {
            UnaryOperator<Api> updater = update(federatedApi);
            updateFederatedApiDomainService.update(federatedApi.getId(), updater, auditInfo, primaryOwner, bulk.get());
            var unsupportedProviderIds = stream(integrationApi.plans())
                .filter(plan -> plan.type() == null)
                .map(IntegrationApi.Plan::id)
                .collect(Collectors.toSet());
            var existingPlans = planCrudService.findByApiId(federatedApi.getId());
            var keptPlans = existingPlans
                .stream()
                .filter(plan -> isKeptAsIs(plan, unsupportedProviderIds, federatedApi))
                .toList();
            var keptPlanIds = keptPlans.stream().map(Plan::getId).collect(Collectors.toSet());
            var keptProviderIds = keptPlans
                .stream()
                .filter(plan -> plan.getFederatedPlanDefinition() != null)
                .map(IngestFederatedApisUseCase::providerId)
                .collect(Collectors.toSet());
            Collection<Plan> plans = existingPlans
                .stream()
                .filter(plan -> !keptPlanIds.contains(plan.getId()))
                .toList();
            Map<String, Plan> existingPlanMap = plans.stream().collect(Collectors.toMap(Plan::getId, p -> p));
            // Removals are decided on every plan the agent sent, so holding a new plan back never removes an existing one.
            Map<String, Plan> integrationPlanMap = ingestablePlans(integrationApi, keptProviderIds)
                .map(plan -> PlanModelFactory.fromIntegration(plan, federatedApi))
                .filter(plan -> !keptPlanIds.contains(plan.getId()))
                .collect(Collectors.toMap(Plan::getId, p -> p));

            if (integration.keepsPlansNoLongerSent()) {
                markPlansNoLongerSent(plans, sentPlanIds(integrationApi, federatedApi), bulk.auditInfo());
            } else {
                removePlansNoLongerSent(plans, integrationPlanMap, federatedApi, auditInfo, bulk);
            }
            createOrUpdatePlans(integrationPlanMap, existingPlanMap, federatedApi, integration, bulk);
            ingestPages(integrationApi, federatedApi, bulk);
        } catch (Exception e) {
            log.warn("An error occurred while updating api {}", federatedApi, e);
        }
    }

    private void ingestPages(IntegrationApi integrationApi, Api federatedApi, ApiIndexerDomainService.Bulk bulk) {
        var ingestedPagesNames = integrationApi.pages().stream().map(IntegrationApi.Page::filename).toList();
        clearIngestedApiDocumentationDomainService.clearIngestedPagesOf(federatedApi.getId(), ingestedPagesNames, bulk.auditInfo());
        var pagesOfApi = pageQueryService.searchByApiId(federatedApi.getId());
        var existingPages = pagesOfApi
            .stream()
            .filter(IngestFederatedApisUseCase::isUpdatableByProvider)
            .collect(Collectors.toMap(Page::getName, Function.identity(), (first, second) -> first.isIngested() ? first : second));
        List<Page> updatedOrNewPages = stream(integrationApi.pages())
            .flatMap(page -> buildPage(page, integrationApi, federatedApi.getId()))
            .filter(page -> existingPages.containsKey(page.getName()) || !isNameTakenInGravitee(page, pagesOfApi))
            .map(page -> {
                /*
                 * We let agent choose coherent page name and rely on it to updating
                 */
                Page existingPage = existingPages.get(page.getName());
                if (existingPage == null) {
                    return createApiDocumentationDomainService.createPage(page, bulk.auditInfo());
                } else {
                    // The provider owns the content; visibility, publication, placement and viewer settings belong to the publisher
                    var updatedPage = existingPage
                        .toBuilder()
                        .name(page.getName())
                        .type(page.getType())
                        .content(page.getContent())
                        .updatedAt(page.getUpdatedAt())
                        .ingested(true)
                        .build();
                    return updateApiDocumentationDomainService.updatePage(updatedPage, existingPage, bulk.auditInfo());
                }
            })
            .toList();
        updatedOrNewPages
            .stream()
            .filter(Page::isHomepage)
            .sorted(Comparator.comparing(Page::getCreatedAt).reversed())
            .map(Page::getId)
            .distinct()
            .findFirst()
            .ifPresent(homepageId -> homepageDomainService.setPreviousHomepageToFalse(federatedApi.getId(), homepageId));
    }

    private void removePlansNoLongerSent(
        Collection<Plan> plans,
        Map<String, Plan> integrationPlanMap,
        Api federatedApi,
        AuditInfo auditInfo,
        ApiIndexerDomainService.Bulk bulk
    ) {
        for (Plan existing : plans) {
            if (!integrationPlanMap.containsKey(existing.getId())) {
                log.debug("Plan has been removed in provider, so close and delete all subscriptions from APIM");
                subscriptionQueryService
                    .findActiveSubscriptionsByPlan(existing.getId())
                    .forEach(activeSubscription ->
                        closeSubscriptionDomainService.closeSubscription(activeSubscription.getId(), federatedApi, auditInfo)
                    );

                //Delete all subscriptions
                subscriptionQueryService
                    .findSubscriptionsByPlan(existing.getId())
                    .forEach(subscription -> deleteSubscriptionDomainService.delete(subscription, auditInfo));
                log.debug("Plan has been removed in provider, so finally delete the plan from APIM");
                deletePlanDomainService.delete(existing, bulk.auditInfo());
            }
        }
    }

    /** Every plan the agent sent counts as found, a plan of a type APIM cannot ingest included. */
    private static Set<String> sentPlanIds(IntegrationApi integrationApi, Api federatedApi) {
        return stream(integrationApi.plans())
            .map(plan -> PlanModelFactory.federatedPlanId(plan.id(), federatedApi))
            .collect(Collectors.toSet());
    }

    /**
     * A plan the provider no longer sends is kept with its subscriptions and marked: nothing is closed and nothing is sent
     * to the agent. The mark is removed once the provider sends the plan again.
     */
    private void markPlansNoLongerSent(Collection<Plan> plans, Set<String> sentPlanIds, AuditInfo auditInfo) {
        for (Plan existing : plans) {
            var definition = existing.getFederatedPlanDefinition();
            if (definition == null) {
                continue;
            }
            var sent = sentPlanIds.contains(existing.getId());
            if (sent && definition.isNotFoundAtProvider()) {
                log.info("Plan {} of API {} is sent by the provider again: mark removed", existing.getId(), existing.getReferenceId());
                updateNotFoundMark(existing, null, auditInfo);
            } else if (!sent && !definition.isNotFoundAtProvider() && existing.getPlanStatus() != PlanStatus.CLOSED) {
                log.info(
                    "Plan {} of API {} is no longer sent by the provider: kept and marked",
                    existing.getId(),
                    existing.getReferenceId()
                );
                updateNotFoundMark(existing, Date.from(TimeProvider.instantNow()), auditInfo);
                notifyApiOwner(existing, auditInfo);
            }
        }
    }

    /** A federated API has no notification settings: the API primary owner is notified directly, once, when the plan is marked. */
    private void notifyApiOwner(Plan plan, AuditInfo auditInfo) {
        triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
            auditInfo.organizationId(),
            auditInfo.environmentId(),
            new FederatedPlanNotFoundApiHookContext(plan.getReferenceId(), plan.getId())
        );
    }

    private void updateNotFoundMark(Plan existing, Date notFoundSince, AuditInfo auditInfo) {
        var updated = planCrudService.update(
            existing
                .toBuilder()
                .federatedPlanDefinition(existing.getFederatedPlanDefinition().toBuilder().notFoundSince(notFoundSince).build())
                .updatedAt(TimeProvider.now())
                .build()
        );
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(existing.getReferenceId())
                .event(PlanAuditEvent.PLAN_UPDATED)
                .actor(auditInfo.actor())
                .oldValue(existing)
                .newValue(updated)
                .createdAt(TimeProvider.now())
                .properties(Map.of(AuditProperties.PLAN, existing.getId()))
                .build()
        );
    }

    private void createOrUpdatePlans(
        Map<String, Plan> integrationPlanMap,
        Map<String, Plan> existingPlanMap,
        Api federatedApi,
        Integration.ApiIntegration integration,
        ApiIndexerDomainService.Bulk bulk
    ) {
        for (String integratedPlanId : integrationPlanMap.keySet()) {
            Plan planToUpdate = integrationPlanMap.get(integratedPlanId);
            if (existingPlanMap.containsKey(integratedPlanId)) {
                var storedType = securityType(existingPlanMap.get(integratedPlanId));
                var incomingType = securityType(planToUpdate);
                if (!Objects.equals(storedType, incomingType)) {
                    log.warn(
                        "Not updating plan {} of API {}: the provider sent type {} for a plan stored as {}",
                        integratedPlanId,
                        federatedApi.getId(),
                        incomingType,
                        storedType
                    );
                    continue;
                }
                log.debug("Plan has been updated in provider, so update in APIM");
                // An existing plan keeps the validation mode its API owner set: ingest only sets it on creation.
                var toUpdate = planToUpdate.toBuilder().validation(null).build();
                updatePlanDomainService.update(toUpdate, List.of(), Map.of(), null, bulk.auditInfo());
            } else if (isOffered(planToUpdate, integration)) {
                log.debug("New plan in provider, so create in APIM");
                createPlanDomainService.create(planToUpdate, List.of(), federatedApi, bulk.auditInfo());
            }
        }
    }

    /** Stored plans may carry the enum name ("API_KEY") or the label ("api-key"): both read as the label. */
    private static String securityType(Plan plan) {
        var definition = plan.getFederatedPlanDefinition();
        var type = definition != null && definition.getSecurity() != null ? definition.getSecurity().getType() : null;
        var known = PlanSecurityType.valueOfLabel(type);
        return known != null ? known.getLabel() : type;
    }

    /**
     * An mTLS plan is offered only once the agent reports it can subscribe to one.
     */
    private static boolean isOffered(Plan plan, Integration.ApiIntegration integration) {
        if (!plan.getFederatedPlanDefinition().isMtls()) {
            return true;
        }
        var agentState = integration.agentState();
        if (agentState != null && agentState.mtlsSupported()) {
            return true;
        }
        log.warn(
            "Skipping new mTLS plan {} of API {}: the agent of integration {} does not report mTLS support",
            plan.getFederatedPlanDefinition().getProviderId(),
            plan.getReferenceId(),
            integration.id()
        );
        return false;
    }

    /**
     * A plan type APIM cannot ingest maps to no type: skipped so the rest of the API, and of the batch, is still ingested.
     * A plan whose provider id is in {@code keptProviderIds} is already reported as kept as is.
     */
    private static Stream<IntegrationApi.Plan> ingestablePlans(IntegrationApi integrationApi, Set<String> keptProviderIds) {
        return stream(integrationApi.plans()).filter(plan -> {
            if (plan.type() == null) {
                if (!keptProviderIds.contains(plan.id())) {
                    log.warn("Plan [{}] of API [{}] ignored: its type is not supported", plan.id(), integrationApi.id());
                }
                return false;
            }
            return true;
        });
    }

    /**
     * An existing plan APIM can no longer manage is left untouched, subscriptions included: its definition cannot be read, or
     * the provider now sends it with a type APIM does not support.
     */
    private static boolean isKeptAsIs(Plan plan, Set<String> unsupportedProviderIds, Api federatedApi) {
        if (plan.getFederatedPlanDefinition() == null) {
            log.warn("Plan [{}] of API [{}] kept as is: its definition cannot be read", plan.getId(), federatedApi.getId());
            return true;
        }
        if (unsupportedProviderIds.contains(providerId(plan))) {
            log.warn(
                "Plan [{}] of API [{}] kept as is: the provider now sends it with an unsupported type",
                plan.getId(),
                federatedApi.getId()
            );
            return true;
        }
        return false;
    }

    private static String providerId(Plan plan) {
        return plan.getFederatedPlanDefinition().getProviderId();
    }

    /**
     * Specification pages ingested before 4.6.0 carry no ingested flag, so they still match by name. Markdown and AsciiDoc
     * pages are only ingested with the flag: an unflagged one was written in Gravitee and is never taken over.
     */
    private static boolean isUpdatableByProvider(Page page) {
        return page.isIngested() || page.getType() == Page.Type.SWAGGER || page.getType() == Page.Type.ASYNCAPI;
    }

    /** Page names are unique per parent and type: a root page written in Gravitee keeps its name over a provider page. */
    private static boolean isNameTakenInGravitee(Page page, Collection<Page> pagesOfApi) {
        var taken = pagesOfApi
            .stream()
            .anyMatch(
                existing ->
                    !isUpdatableByProvider(existing) &&
                    (existing.getParentId() == null || existing.getParentId().isEmpty()) &&
                    existing.getType() == page.getType() &&
                    page.getName().equals(existing.getName())
            );
        if (taken) {
            log.warn(
                "Skipping ingested page {} of API {}: a page with the same name was created in Gravitee",
                page.getName(),
                page.getReferenceId()
            );
        }
        return taken;
    }

    private Stream<Page> buildPage(IntegrationApi.Page page, IntegrationApi integrationApi, String referenceId) {
        if (page == null || page.pageType() == null) {
            return Stream.empty();
        }
        return switch (page.pageType()) {
            case SWAGGER -> Stream.of(buildSwaggerPage(referenceId, page));
            case ASYNCAPI -> Stream.of(buildAsyncApiPage(referenceId, page));
            case MARKDOWN -> {
                var safety = htmlSanitizer.isSafe(page.content());
                if (!safety.isSafe()) {
                    log.warn(
                        "Skipping ingested markdown page {} of API {}: unsafe content ({}); a version ingested before is kept",
                        page.filename(),
                        referenceId,
                        safety.getRejectedMessage()
                    );
                    yield Stream.empty();
                }
                yield Stream.of(buildDocumentationPage(referenceId, page, Page.Type.MARKDOWN));
            }
            case ASCIIDOC -> Stream.of(buildDocumentationPage(referenceId, page, Page.Type.ASCIIDOC));
            case MARKDOWN_TEMPLATE -> {
                log.error("Impossible to import {} documentation for {}", page.pageType(), integrationApi.name());
                yield Stream.empty();
            }
        };
    }

    private Page buildSwaggerPage(String referenceId, IntegrationApi.Page page) {
        var now = Date.from(TimeProvider.instantNow());
        return Page.builder()
            .id(UuidString.generateRandom())
            .name(page.filename())
            .content(page.content())
            .type(Page.Type.SWAGGER)
            .referenceId(referenceId)
            .referenceType(Page.ReferenceType.API)
            .published(true)
            .visibility(Page.Visibility.PRIVATE)
            .homepage(true)
            .configuration(Map.of("tryIt", "true", "viewer", "Swagger"))
            .createdAt(now)
            .updatedAt(now)
            .ingested(true)
            .build();
    }

    private Page buildAsyncApiPage(String referenceId, IntegrationApi.Page page) {
        var now = Date.from(TimeProvider.instantNow());
        return Page.builder()
            .id(UuidString.generateRandom())
            .name(page.filename())
            .content(page.content())
            .type(Page.Type.ASYNCAPI)
            .referenceId(referenceId)
            .referenceType(Page.ReferenceType.API)
            .published(true)
            .visibility(Page.Visibility.PRIVATE)
            .homepage(true)
            .createdAt(now)
            .updatedAt(now)
            .ingested(true)
            .build();
    }

    private Page buildDocumentationPage(String referenceId, IntegrationApi.Page page, Page.Type type) {
        var now = Date.from(TimeProvider.instantNow());
        return Page.builder()
            .id(UuidString.generateRandom())
            .name(page.filename())
            .content(page.content())
            .type(type)
            .referenceId(referenceId)
            .referenceType(Page.ReferenceType.API)
            .published(true)
            .visibility(Page.Visibility.PRIVATE)
            .homepage(false)
            .createdAt(now)
            .updatedAt(now)
            .ingested(true)
            .build();
    }

    static UnaryOperator<Api> update(Api newOne) {
        return previousApi ->
            previousApi
                .toBuilder()
                .name(newOne.getName())
                .description(newOne.getDescription())
                .version(newOne.getVersion())
                .apiDefinitionValue(newOne.getApiDefinitionValue())
                .build();
    }

    private static List<ApiMetadata> metadata(IntegrationApi api, Api federatedApi) {
        return stream(api.metadata())
            .map(md -> {
                var format = switch (md.format()) {
                    case STRING -> Metadata.MetadataFormat.STRING;
                    case NUMERIC -> Metadata.MetadataFormat.NUMERIC;
                    case MAIL -> Metadata.MetadataFormat.MAIL;
                    case DATE -> Metadata.MetadataFormat.DATE;
                    case URL -> Metadata.MetadataFormat.URL;
                    case BOOLEAN -> Metadata.MetadataFormat.BOOLEAN;
                };
                return ApiMetadata.builder()
                    .apiId(federatedApi.getId())
                    .name(md.name())
                    .key(md.name())
                    .value(md.value())
                    .format(format)
                    .build();
            })
            .toList();
    }

    public record Input(String organizationId, String ingestJobId, List<IntegrationApi> apisToIngest, boolean completed) {}
}
