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
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.documentation.domain_service.ClearIngestedApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.CreateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.HomepageDomainService;
import io.gravitee.apim.core.documentation.domain_service.UpdateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.query_service.PageQueryService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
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
import io.gravitee.rest.api.service.common.UuidString;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

                try (var bulk = apiIndexerDomainService.bulk(auditInfo)) {
                    for (IntegrationApi api : input.apisToIngest) {
                        var integration = integrationCrudService
                            .findApiIntegrationById(job.getSourceId())
                            .orElseThrow(() -> new IllegalStateException("Integration %s not found".formatted(job.getSourceId())));
                        var federatedApi = ApiModelFactory.fromIngestionJob(api, job, integration);

                        apiCrudService
                            .findById(federatedApi.getId())
                            .ifPresentOrElse(
                                existingApi -> updateApi(bulk, federatedApi, api, auditInfo, primaryOwner),
                                () -> createApi(bulk, federatedApi, api, auditInfo, primaryOwner)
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

            ingestablePlans(integrationApi)
                .map(plan -> PlanModelFactory.fromIntegration(plan, federatedApi))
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
        AuditInfo auditInfo,
        PrimaryOwnerEntity primaryOwner
    ) {
        log.debug("API already ingested [id={}] [name={}], performing update", federatedApi.getId(), federatedApi.getName());
        try {
            UnaryOperator<Api> updater = update(federatedApi);
            updateFederatedApiDomainService.update(federatedApi.getId(), updater, auditInfo, primaryOwner, bulk.get());
            Collection<Plan> plans = planCrudService.findByApiId(federatedApi.getId());
            List<Plan> ingestedPlans = ingestablePlans(integrationApi)
                .map(plan -> PlanModelFactory.fromIntegration(plan, federatedApi))
                .toList();
            Map<String, Plan> followedPlans = followedPlans(plans, ingestedPlans);

            for (Plan existing : plans) {
                if (!followedPlans.containsKey(existing.getId())) {
                    log.debug("Plan has been removed in provider, so close and delete all subscriptions from APIM");
                    // The provider already dropped the plan: unsubscribing would revoke access it may have moved to another plan
                    subscriptionQueryService
                        .findActiveSubscriptionsByPlan(existing.getId())
                        .forEach(activeSubscription ->
                            closeSubscriptionDomainService.closeWithoutUnsubscribingFromProvider(activeSubscription.getId(), auditInfo)
                        );

                    //Delete all subscriptions
                    subscriptionQueryService
                        .findSubscriptionsByPlan(existing.getId())
                        .forEach(subscription -> deleteSubscriptionDomainService.delete(subscription, auditInfo));
                    log.debug("Plan has been removed in provider, so finally delete the plan from APIM");
                    deletePlanDomainService.delete(existing, bulk.auditInfo());
                }
            }
            followedPlans.forEach((existingId, ingested) -> {
                log.debug("Plan has been updated in provider, so update in APIM");
                var planToUpdate = ingested.toBuilder().id(existingId).build();
                updatePlanDomainService.update(planToUpdate, List.of(), Map.of(), null, bulk.auditInfo());
            });
            for (Plan ingested : ingestedPlans) {
                if (!followedPlans.containsValue(ingested)) {
                    log.debug("New plan in provider, so create in APIM");
                    createPlanDomainService.create(ingested, List.of(), federatedApi, bulk.auditInfo());
                }
            }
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
        } catch (Exception e) {
            log.warn("An error occurred while updating api {}", federatedApi, e);
        }
    }

    /**
     * A plan type APIM cannot ingest maps to no type: skipped so the rest of the API, and of the batch, is still ingested.
     */
    private static Stream<IntegrationApi.Plan> ingestablePlans(IntegrationApi integrationApi) {
        return stream(integrationApi.plans()).filter(plan -> {
            if (plan.type() == null) {
                log.warn("Plan [{}] of API [{}] ignored: its type is not supported", plan.id(), integrationApi.id());
                return false;
            }
            return true;
        });
    }

    /**
     * Maps the id of each existing plan to keep to the ingested plan it now follows. A plan follows the ingested plan with its
     * provider id. A plan the provider no longer sends follows a new plan of the same security type when exactly one plan leaves
     * and exactly one arrives with their stable id or, for a plan ingested before the provider sent stable ids, when it is the
     * only plan leaving and the only new plan carries a stable id. A closed plan never follows a new plan.
     */
    private static Map<String, Plan> followedPlans(Collection<Plan> existingPlans, List<Plan> ingestedPlans) {
        var ingestedByProviderId = ingestedPlans.stream().collect(Collectors.toMap(IngestFederatedApisUseCase::providerId, p -> p));
        var followed = new HashMap<String, Plan>();
        existingPlans.forEach(existing -> {
            var ingested = ingestedByProviderId.get(providerId(existing));
            if (ingested != null) {
                followed.put(existing.getId(), ingested);
            }
        });

        var removed = existingPlans
            .stream()
            .filter(plan -> !followed.containsKey(plan.getId()) && !plan.isClosed())
            .toList();
        var added = ingestedPlans
            .stream()
            .filter(plan -> !followed.containsValue(plan))
            .toList();
        followed.putAll(successors(removed, added));
        return followed;
    }

    private static Map<String, Plan> successors(List<Plan> removed, List<Plan> added) {
        if (removed.size() == 1 && added.size() == 1 && stableId(removed.get(0)) == null && stableId(added.get(0)) != null) {
            return isSameSecurityType(removed.get(0), added.get(0)) ? Map.of(removed.get(0).getId(), added.get(0)) : Map.of();
        }

        var removedByStableId = groupByStableId(removed);
        var addedByStableId = groupByStableId(added);
        return removedByStableId
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue().size() == 1 && addedByStableId.getOrDefault(entry.getKey(), List.of()).size() == 1)
            .filter(entry -> isSameSecurityType(entry.getValue().get(0), addedByStableId.get(entry.getKey()).get(0)))
            .collect(Collectors.toMap(entry -> entry.getValue().get(0).getId(), entry -> addedByStableId.get(entry.getKey()).get(0)));
    }

    private static Map<String, List<Plan>> groupByStableId(List<Plan> plans) {
        return plans
            .stream()
            .filter(plan -> stableId(plan) != null)
            .collect(Collectors.groupingBy(IngestFederatedApisUseCase::stableId));
    }

    private static boolean isSameSecurityType(Plan removed, Plan added) {
        return Objects.equals(removed.getPlanSecurity().getType(), added.getPlanSecurity().getType());
    }

    private static String providerId(Plan plan) {
        return plan.getFederatedPlanDefinition().getProviderId();
    }

    private static String stableId(Plan plan) {
        return plan.getFederatedPlanDefinition().getStableId();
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
