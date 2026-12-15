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
package io.gravitee.apim.core.analytics.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fakes.FakeAnalyticsQueryService;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.InstanceQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.gateway.model.Instance;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FindApiMetricsDetailUseCaseTest {

    private static final String API_ID = "api-id";
    private static final String REQUEST_ID = "request-id";
    private static final String APP_ID = "app-id";
    private static final String PLAN_ID = "plan-id";

    FakeAnalyticsQueryService fakeAnalyticsQueryService = new FakeAnalyticsQueryService();
    ApplicationCrudServiceInMemory applicationCrudServiceInMemory = new ApplicationCrudServiceInMemory();
    PlanCrudServiceInMemory planCrudServiceInMemory = new PlanCrudServiceInMemory();
    InstanceQueryServiceInMemory instanceQueryServiceInMemory = new InstanceQueryServiceInMemory();
    ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);

    FindApiMetricsDetailUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new FindApiMetricsDetailUseCase(
            fakeAnalyticsQueryService,
            applicationCrudServiceInMemory,
            planCrudServiceInMemory,
            instanceQueryServiceInMemory,
            new EndUserDisplaySettingDomainService(parametersQueryService)
        );
    }

    @AfterEach
    void tearDown() {
        fakeAnalyticsQueryService.apiMetricsDetail = null;
        GraviteeContext.cleanContext();
    }

    @Test
    void should_return_empty_api_analytic() {
        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));
        assertThat(result).isNotNull();
        assertThat(result.apiMetricsDetail()).isEmpty();
    }

    @Test
    void should_return_api_analytic_with_unknow_app_and_plan() {
        var applicationId = "unknown-app-id";
        var planId = "unknown-plan-id";
        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder()
            .apiId(API_ID)
            .applicationId(applicationId)
            .planId(planId)
            .build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result).isNotNull();
        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getApplication())
                .extracting(BaseApplicationEntity::getId, BaseApplicationEntity::getName)
                .containsExactly(applicationId, "Unknown");

            assertThat(apiMetricsDetail.getPlan())
                .extracting(GenericPlanEntity::getId, GenericPlanEntity::getName)
                .containsExactly(planId, "Unknown");
        });
    }

    @Test
    void should_describe_the_plan_without_its_gateway_details() {
        var plan = fixtures.core.model.PlanFixtures.HttpV4.anApiKey().toBuilder().id(PLAN_ID).build();
        plan.getPlanDefinitionHttpV4().getSecurity().setConfiguration("{\"propagateApiKey\":true}");
        planCrudServiceInMemory.initWith(List.of(plan));
        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder().apiId(API_ID).requestId(REQUEST_ID).planId(PLAN_ID).build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getPlan().getName()).isEqualTo(plan.getName());
            assertThat(apiMetricsDetail.getPlan().getPlanSecurity().getType()).isEqualTo(plan.getPlanSecurity().getType());
            assertThat(apiMetricsDetail.getPlan().getPlanSecurity().getConfiguration()).isNull();
        });
    }

    @Test
    void should_return_an_api_analytic() {
        var appName = "app-name";
        applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id(APP_ID).name(appName).build()));

        var planName = "plan-name";
        planCrudServiceInMemory.initWith(
            List.of(fixtures.core.model.PlanFixtures.aPlanHttpV4().toBuilder().id(PLAN_ID).name(planName).build())
        );

        var transactionId = "transaction-id";
        var host = "request.host.example.com";
        var uri = "/example/api";
        var status = 200;
        var requestContentLength = 100L;
        var responseContentLength = 200L;
        var gatewayLatency = 300;
        var gatewayResponseTime = 400;
        var endpointResponseTime = 100;
        var remoteAddress = "192.168.1.1";
        var endpoint = "https://endpoint.example.com/foo";
        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder()
            .apiId(API_ID)
            .requestId(REQUEST_ID)
            .applicationId(APP_ID)
            .planId(PLAN_ID)
            .transactionId(transactionId)
            .host(host)
            .uri(uri)
            .status(status)
            .requestContentLength(requestContentLength)
            .responseContentLength(responseContentLength)
            .gatewayLatency(gatewayLatency)
            .gatewayResponseTime(gatewayResponseTime)
            .gateway(null)
            .remoteAddress(remoteAddress)
            .method(HttpMethod.GET)
            .endpointResponseTime(endpointResponseTime)
            .endpoint(endpoint)
            .build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result).isNotNull();
        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getApiId()).isEqualTo(API_ID);
            assertThat(apiMetricsDetail.getRequestId()).isEqualTo(REQUEST_ID);
            assertThat(apiMetricsDetail.getTransactionId()).isEqualTo(transactionId);
            assertThat(apiMetricsDetail.getHost()).isEqualTo(host);
            assertThat(apiMetricsDetail.getUri()).isEqualTo(uri);
            assertThat(apiMetricsDetail.getStatus()).isEqualTo(status);
            assertThat(apiMetricsDetail.getRequestContentLength()).isEqualTo(requestContentLength);
            assertThat(apiMetricsDetail.getResponseContentLength()).isEqualTo(responseContentLength);
            assertThat(apiMetricsDetail.getGatewayLatency()).isEqualTo(gatewayLatency);
            assertThat(apiMetricsDetail.getGatewayResponseTime()).isEqualTo(gatewayResponseTime);
            assertThat(apiMetricsDetail.getRemoteAddress()).isEqualTo(remoteAddress);
            assertThat(apiMetricsDetail.getMethod()).isEqualTo(HttpMethod.GET);
            assertThat(apiMetricsDetail.getEndpointResponseTime()).isEqualTo(endpointResponseTime);
            assertThat(apiMetricsDetail.getEndpoint()).isEqualTo(endpoint);
            assertThat(apiMetricsDetail.getGateway()).isNull();
            assertThat(apiMetricsDetail.getGatewayHostname()).isNull();
            assertThat(apiMetricsDetail.getGatewayIp()).isNull();

            assertThat(apiMetricsDetail.getApplication())
                .extracting(BaseApplicationEntity::getId, BaseApplicationEntity::getName)
                .containsExactly(APP_ID, appName);

            assertThat(apiMetricsDetail.getPlan())
                .extracting(GenericPlanEntity::getId, GenericPlanEntity::getName)
                .containsExactly(PLAN_ID, planName);
        });
    }

    @Test
    void should_return_api_analytic_with_gateway_hostname_and_ip() {
        var appName = "app-name";
        applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id(APP_ID).name(appName).build()));

        var planName = "plan-name";
        planCrudServiceInMemory.initWith(
            List.of(fixtures.core.model.PlanFixtures.aPlanHttpV4().toBuilder().id(PLAN_ID).name(planName).build())
        );

        var instanceId = "instance-id";
        var gatewayHostname = "gateway.example.com";
        var gatewayIp = "192.168.1.100";
        instanceQueryServiceInMemory.initWith(
            List.of(
                Instance.builder()
                    .id(instanceId)
                    .hostname(gatewayHostname)
                    .ip(gatewayIp)
                    .environments(Set.of(GraviteeContext.getCurrentEnvironment()))
                    .build()
            )
        );

        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder()
            .apiId(API_ID)
            .requestId(REQUEST_ID)
            .applicationId(APP_ID)
            .planId(PLAN_ID)
            .gateway(instanceId)
            .build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result).isNotNull();
        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getGateway()).isEqualTo(instanceId);
            assertThat(apiMetricsDetail.getGatewayHostname()).isEqualTo(gatewayHostname);
            assertThat(apiMetricsDetail.getGatewayIp()).isEqualTo(gatewayIp);
        });
    }

    @Test
    void should_return_api_analytic_without_gateway_fields_when_instance_not_found() {
        var appName = "app-name";
        applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id(APP_ID).name(appName).build()));

        var planName = "plan-name";
        planCrudServiceInMemory.initWith(
            List.of(fixtures.core.model.PlanFixtures.aPlanHttpV4().toBuilder().id(PLAN_ID).name(planName).build())
        );

        var instanceId = "non-existent-instance-id";
        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder()
            .apiId(API_ID)
            .requestId(REQUEST_ID)
            .applicationId(APP_ID)
            .planId(PLAN_ID)
            .gateway(instanceId)
            .build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result).isNotNull();
        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getGateway()).isEqualTo(instanceId);
            assertThat(apiMetricsDetail.getGatewayHostname()).isNull();
            assertThat(apiMetricsDetail.getGatewayIp()).isNull();
        });
    }

    @Test
    void should_not_return_the_kafka_principal_while_the_organization_hides_the_end_user() {
        fakeAnalyticsQueryService.apiMetricsDetail = aNativeConnectionMetricsDetail();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result.apiMetricsDetail()).hasValueSatisfying(detail ->
            assertThat(detail.getAdditionalMetrics()).containsOnlyKeys(NativeApiMetricKeys.CLIENT_ID)
        );
        assertThat(fakeAnalyticsQueryService.apiMetricsDetail.getAdditionalMetrics()).containsKey(NativeApiMetricKeys.PRINCIPAL);
    }

    @Test
    void should_return_the_kafka_principal_while_the_organization_displays_the_end_user() {
        givenTheOrganizationDisplaysEndUsers();
        fakeAnalyticsQueryService.apiMetricsDetail = aNativeConnectionMetricsDetail();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result.apiMetricsDetail()).hasValueSatisfying(detail ->
            assertThat(detail.getAdditionalMetrics()).containsOnly(
                Map.entry(NativeApiMetricKeys.CLIENT_ID, "orders-client"),
                Map.entry(NativeApiMetricKeys.PRINCIPAL, "User:alice")
            )
        );
    }

    @Test
    void should_report_zero_when_the_metrics_detail_has_no_content_length() {
        applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id(APP_ID).name("app-name").build()));
        planCrudServiceInMemory.initWith(
            List.of(fixtures.core.model.PlanFixtures.aPlanHttpV4().toBuilder().id(PLAN_ID).name("plan-name").build())
        );
        fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder().apiId(API_ID).requestId(REQUEST_ID).build();

        var result = useCase.execute(GraviteeContext.getExecutionContext(), new FindApiMetricsDetailUseCase.Input(API_ID, REQUEST_ID));

        assertThat(result.apiMetricsDetail()).hasValueSatisfying(apiMetricsDetail -> {
            assertThat(apiMetricsDetail.getRequestContentLength()).isZero();
            assertThat(apiMetricsDetail.getResponseContentLength()).isZero();
        });
    }

    private static ApiMetricsDetail aNativeConnectionMetricsDetail() {
        return ApiMetricsDetail.builder()
            .apiId(API_ID)
            .requestId(REQUEST_ID)
            .additionalMetrics(Map.of(NativeApiMetricKeys.CLIENT_ID, "orders-client", NativeApiMetricKeys.PRINCIPAL, "User:alice"))
            .build();
    }

    private void givenTheOrganizationDisplaysEndUsers() {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, GraviteeContext.getExecutionContext().getOrganizationId(), ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);
    }
}
