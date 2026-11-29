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
package io.gravitee.rest.api.portal.rest.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.Policy;
import io.gravitee.definition.model.Rule;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.definition.model.flow.Step;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.v4.nativeapi.NativePlanEntity;
import io.gravitee.rest.api.portal.rest.model.PeriodTimeUnit;
import io.gravitee.rest.api.portal.rest.model.Plan;
import io.gravitee.rest.api.portal.rest.model.Plan.SecurityEnum;
import io.gravitee.rest.api.portal.rest.model.Plan.ValidationEnum;
import io.gravitee.rest.api.portal.rest.model.PlanMode;
import io.gravitee.rest.api.portal.rest.model.TimePeriodConfiguration;
import java.time.Instant;
import java.util.*;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class PlanMapperTest {

    private static final String PLAN_API = "my-plan-api";
    private static final String PLAN_ID = "my-plan-id";
    private static final String PLAN_CHARACTERISTIC = "my-plan-characteristic";
    private static final String PLAN_COMMENT_MESSAGE = "my-plan-comment-message";
    private static final String PLAN_DESCRIPTION = "my-plan-description";
    private static final String PLAN_GROUP = "my-plan-group";
    private static final String PLAN_NAME = "my-plan-name";
    private static final String PLAN_RULE_POLICY_CONFIGURATION = "my-plan-rule-policy-configuration";
    private static final String PLAN_RULE_POLICY_NAME = "my-plan-rule-policy-name";
    private static final String PLAN_RULE_DESCRIPTION = "my-plan-rule-description";
    private static final String PLAN_PATH = "my-plan-path";
    private static final String PLAN_SECURITY_DEFINITINON = "my-plan-security-definition";
    private static final String PLAN_SELECTION_RULE = "my-plan-selection-rule";
    private static final String PLAN_TAG = "my-plan-tag";
    private static final String RATE_LIMIT = "rate-limit";
    private static final String QUOTA = "quota";

    private PlanEntity planEntityV2;
    private io.gravitee.rest.api.model.v4.plan.PlanEntity planEntityV4;

    private final Instant now = Instant.now();
    private final Date nowDate = Date.from(now);

    private final PlanMapper planMapper = new PlanMapper();

    @BeforeEach
    public void init() {
        this.preparePlanEntityV2();
        this.preparePlanEntityV4();
    }

    @Test
    public void testConvertWithSubscriptionsV2() {
        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);

        List<String> characteristics = responsePlan.getCharacteristics();
        assertNotNull(characteristics);
        assertEquals(1, characteristics.size());
        assertEquals(PLAN_CHARACTERISTIC, characteristics.get(0));
        assertEquals(PLAN_COMMENT_MESSAGE, responsePlan.getCommentQuestion());
        assertTrue(responsePlan.getCommentRequired());
        assertEquals(PLAN_DESCRIPTION, responsePlan.getDescription());
        assertEquals(PLAN_ID, responsePlan.getId());
        assertEquals(PLAN_NAME, responsePlan.getName());
        assertEquals(1, responsePlan.getOrder().intValue());
        assertEquals(SecurityEnum.API_KEY, responsePlan.getSecurity());
        assertEquals(ValidationEnum.AUTO, responsePlan.getValidation());
        assertEquals(PlanMode.STANDARD, responsePlan.getMode());
    }

    @Test
    public void testConvertWithSubscriptionsV4() {
        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);

        List<String> characteristics = responsePlan.getCharacteristics();
        assertNotNull(characteristics);
        assertEquals(1, characteristics.size());
        assertEquals(PLAN_CHARACTERISTIC, characteristics.get(0));
        assertEquals(PLAN_COMMENT_MESSAGE, responsePlan.getCommentQuestion());
        assertTrue(responsePlan.getCommentRequired());
        assertEquals(PLAN_DESCRIPTION, responsePlan.getDescription());
        assertEquals(PLAN_ID, responsePlan.getId());
        assertEquals(PLAN_NAME, responsePlan.getName());
        assertEquals(1, responsePlan.getOrder().intValue());
        assertEquals(SecurityEnum.API_KEY, responsePlan.getSecurity());
        assertEquals(ValidationEnum.AUTO, responsePlan.getValidation());
        assertEquals(PlanMode.STANDARD, responsePlan.getMode());
    }

    @Test
    public void testConvertPushPlan() {
        planEntityV2.setSecurity(null);
        planEntityV2.setSecurityDefinition(null);
        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);

        assertNull(responsePlan.getSecurity());
    }

    @Test
    public void shouldMapNoRateLimitOrQuotaV2() {
        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        assertNull(responsePlan.getUsageConfiguration().getRateLimit());
        assertNull(responsePlan.getUsageConfiguration().getQuota());
    }

    @Test
    public void shouldMapNoRateLimitOrQuotaV4() {
        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        assertNull(responsePlan.getUsageConfiguration().getRateLimit());
        assertNull(responsePlan.getUsageConfiguration().getQuota());
    }

    @Test
    public void shouldMapNoRateLimitOrQuotaWithoutFlowsV2() {
        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        assertNull(responsePlan.getUsageConfiguration().getRateLimit());
        assertNull(responsePlan.getUsageConfiguration().getQuota());
    }

    @Test
    public void shouldMapNoRateLimitOrQuotaWithoutFlowsV4() {
        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        assertNull(responsePlan.getUsageConfiguration().getRateLimit());
        assertNull(responsePlan.getUsageConfiguration().getQuota());
    }

    @Test
    public void shouldMapMultipleRateLimitsToOneV2() {
        var stepNoLimit = new Step();
        stepNoLimit.setPolicy(RATE_LIMIT);
        stepNoLimit.setConfiguration("{ \"rate\": { \"periodTime\": 2, \"periodTimeUnit\": \"MONTHS\" } }");
        stepNoLimit.setEnabled(true);

        var stepStaticLimitMostRestrictive = new Step();
        stepStaticLimitMostRestrictive.setPolicy(RATE_LIMIT);
        stepStaticLimitMostRestrictive.setConfiguration(
            "{ \"rate\": { \"limit\": 25, \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }"
        );
        stepStaticLimitMostRestrictive.setEnabled(true);

        var stepLowLimit = new Step();
        stepLowLimit.setPolicy(RATE_LIMIT);
        stepLowLimit.setConfiguration(
            "{ \"rate\": { \"limit\": 2, \"dynamicLimit\": 25, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" }}"
        );
        stepLowLimit.setEnabled(true);

        var stepDisabledLowestLimit = new Step();
        stepDisabledLowestLimit.setPolicy(RATE_LIMIT);
        stepDisabledLowestLimit.setConfiguration("{ \"rate\": { \"limit\": 1, \"periodTime\": 8, \"periodTimeUnit\": \"DAYS\" } }");
        stepDisabledLowestLimit.setEnabled(false);

        var flow1 = new Flow();
        flow1.setPre(List.of(stepNoLimit, stepStaticLimitMostRestrictive));

        var flow2 = new Flow();
        flow2.setPre(List.of(stepLowLimit, stepDisabledLowestLimit));

        planEntityV2.setFlows(List.of(flow1, flow2));
        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        var rateLimitConfig = responsePlan.getUsageConfiguration().getRateLimit();
        assertNotNull(rateLimitConfig);
        assertEquals(25L, rateLimitConfig.getLimit());
        assertEquals(4, rateLimitConfig.getPeriodTime());
        assertEquals(PeriodTimeUnit.HOURS, rateLimitConfig.getPeriodTimeUnit());
    }

    @Test
    public void shouldMapMultipleRateLimitsToOneV4() {
        var stepNoLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepNoLimit.setPolicy(RATE_LIMIT);
        stepNoLimit.setConfiguration("{ \"rate\": { \"periodTime\": 2, \"periodTimeUnit\": \"MONTHS\" } }");
        stepNoLimit.setEnabled(true);

        var stepEnabledLongestDuration = new io.gravitee.definition.model.v4.flow.step.Step();
        stepEnabledLongestDuration.setPolicy(RATE_LIMIT);
        stepEnabledLongestDuration.setConfiguration("{ \"rate\": { \"limit\": 25, \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }");
        stepEnabledLongestDuration.setEnabled(true);

        var stepLowLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepLowLimit.setPolicy(RATE_LIMIT);
        stepLowLimit.setConfiguration(
            "{ \"rate\": { \"limit\": 2, \"dynamicLimit\": 25, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }"
        );
        stepLowLimit.setEnabled(true);

        var stepDisabledLowestLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepDisabledLowestLimit.setPolicy(RATE_LIMIT);
        stepDisabledLowestLimit.setConfiguration("{ \"rate\": { \"limit\": 1, \"periodTime\": 8, \"periodTimeUnit\": \"DAYS\" } }");
        stepDisabledLowestLimit.setEnabled(false);

        var flow1 = new io.gravitee.definition.model.v4.flow.Flow();
        flow1.setRequest(List.of(stepNoLimit, stepEnabledLongestDuration));
        flow1.setEnabled(true);

        var disabledFlow = new io.gravitee.definition.model.v4.flow.Flow();
        disabledFlow.setRequest(List.of(stepLowLimit, stepDisabledLowestLimit));
        disabledFlow.setEnabled(false);

        planEntityV4.setFlows(List.of(flow1, disabledFlow));

        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        var rateLimitConfig = responsePlan.getUsageConfiguration().getRateLimit();
        assertNotNull(rateLimitConfig);
        assertEquals(25L, rateLimitConfig.getLimit());
        assertEquals(4, rateLimitConfig.getPeriodTime());
        assertEquals(PeriodTimeUnit.HOURS, rateLimitConfig.getPeriodTimeUnit());
    }

    @Test
    public void shouldMapMultipleQuotaToOneV2() {
        var stepNoLimit = new Step();
        stepNoLimit.setPolicy(QUOTA);
        stepNoLimit.setConfiguration("{ \"quota\": { \"periodTime\": 2, \"periodTimeUnit\": \"MONTHS\" } }");
        stepNoLimit.setEnabled(true);

        var stepStaticLimitMostRestrictive = new Step();
        stepStaticLimitMostRestrictive.setPolicy(QUOTA);
        stepStaticLimitMostRestrictive.setConfiguration(
            "{ \"quota\": { \"limit\": 25, \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }"
        );
        stepStaticLimitMostRestrictive.setEnabled(true);

        var stepLowLimit = new Step();
        stepLowLimit.setPolicy(QUOTA);
        stepLowLimit.setConfiguration(
            "{ \"quota\": { \"limit\": 2, \"dynamicLimit\": 25, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }"
        );
        stepLowLimit.setEnabled(true);

        var stepDisabledLowestLimit = new Step();
        stepDisabledLowestLimit.setPolicy(QUOTA);
        stepDisabledLowestLimit.setConfiguration("{ \"quota\": { \"limit\": 1, \"periodTime\": 8, \"periodTimeUnit\": \"DAYS\" } }");
        stepDisabledLowestLimit.setEnabled(false);

        var flow1 = new Flow();
        flow1.setPre(List.of(stepNoLimit, stepStaticLimitMostRestrictive));

        var flow2 = new Flow();
        flow2.setPre(List.of(stepLowLimit, stepDisabledLowestLimit));

        planEntityV2.setFlows(List.of(flow1, flow2));

        Plan responsePlan = planMapper.convert(planEntityV2);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        var quotaConfig = responsePlan.getUsageConfiguration().getQuota();
        assertNotNull(quotaConfig);
        assertEquals(25L, quotaConfig.getLimit());
        assertEquals(4, quotaConfig.getPeriodTime());
        assertEquals(PeriodTimeUnit.HOURS, quotaConfig.getPeriodTimeUnit());
    }

    @Test
    public void shouldMapMultipleQuotaToOneV4() {
        var stepNoLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepNoLimit.setPolicy(QUOTA);
        stepNoLimit.setConfiguration("{ \"quota\": { \"periodTime\": 2, \"periodTimeUnit\": \"MONTHS\" } }");
        stepNoLimit.setEnabled(true);

        var stepStaticLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepStaticLimit.setPolicy(QUOTA);
        stepStaticLimit.setConfiguration("{ \"quota\": { \"limit\": 25, \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }");
        stepStaticLimit.setEnabled(true);

        var stepLowLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepLowLimit.setPolicy(QUOTA);
        stepLowLimit.setConfiguration(
            "{ \"quota\": { \"limit\": 2, \"dynamicLimit\": 25, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }"
        );
        stepLowLimit.setEnabled(true);

        var stepDisabledLowestLimit = new io.gravitee.definition.model.v4.flow.step.Step();
        stepDisabledLowestLimit.setPolicy(QUOTA);
        stepDisabledLowestLimit.setConfiguration("{ \"quota\": { \"limit\": 1, \"periodTime\": 8, \"periodTimeUnit\": \"DAYS\" } }");
        stepDisabledLowestLimit.setEnabled(false);

        var flow1 = new io.gravitee.definition.model.v4.flow.Flow();
        flow1.setRequest(List.of(stepNoLimit, stepStaticLimit));
        flow1.setEnabled(true);

        var disabledFlow = new io.gravitee.definition.model.v4.flow.Flow();
        disabledFlow.setRequest(List.of(stepLowLimit, stepDisabledLowestLimit));
        disabledFlow.setEnabled(false);

        planEntityV4.setFlows(List.of(flow1, disabledFlow));

        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        var quotaConfig = responsePlan.getUsageConfiguration().getQuota();
        assertNotNull(quotaConfig);
        assertEquals(25L, quotaConfig.getLimit());
        assertEquals(4, quotaConfig.getPeriodTime());
        assertEquals(PeriodTimeUnit.HOURS, quotaConfig.getPeriodTimeUnit());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = {
            "25",
            "{#api.properties['ratelimit']}",
            "{#properties['ratelimit']}",
            "{#api.properties['not-found']}",
            "{##api.properties['ratelimit']}",
        }
    )
    void should_mark_v4_limit_as_dynamic_without_evaluating_dynamic_limit(String dynamicLimit) {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"dynamicLimit\": \"%s\", \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }".formatted(dynamicLimit)
                )
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertDynamicLimit(rateLimit, 6, PeriodTimeUnit.MINUTES);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "0", "-1", "\"0\"", "\"not-a-number\"" })
    void should_mark_v2_limit_as_dynamic_when_static_limit_is_not_positive(String limit) {
        planEntityV2.setFlows(
            List.of(
                v2FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"limit\": %s, \"dynamicLimit\": \"{#api.properties['ratelimit']}\", \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }".formatted(
                        limit
                    )
                )
            )
        );

        var rateLimit = planMapper.convert(planEntityV2).getUsageConfiguration().getRateLimit();

        assertDynamicLimit(rateLimit, 6, PeriodTimeUnit.MINUTES);
    }

    @Test
    void should_mark_quota_as_dynamic_when_dynamic_limit_is_used() {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    QUOTA,
                    "{ \"quota\": { \"dynamicLimit\": \"{#api.properties['quota']}\", \"periodTime\": 1, \"periodTimeUnit\": \"DAYS\" } }"
                )
            )
        );

        var quota = planMapper.convert(planEntityV4).getUsageConfiguration().getQuota();

        assertDynamicLimit(quota, 1, PeriodTimeUnit.DAYS);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "\"{#api.properties['ratelimit']}\"", "\"not-a-number\"", "-1", "\"-1\"", "10.5" })
    void should_not_map_static_limit_that_is_not_a_positive_number(String limit) {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"limit\": %s, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }".formatted(limit)
                )
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit of a plan whose static limit is not a positive number").isNull();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "\"10\"", "10", "4294967296" })
    void should_map_positive_static_limit_even_when_a_dynamic_limit_is_set(String limit) {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"limit\": %s, \"dynamicLimit\": \"{#api.properties['ratelimit']}\", \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }".formatted(
                        limit
                    )
                )
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(rateLimit.getLimit()).as("limit").isEqualTo(Long.parseLong(limit.replace("\"", "")));
            softly.assertThat(rateLimit.getDynamic()).as("dynamic").isFalse();
        });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "\"\"", "\"  \"", "null" })
    void should_ignore_a_blank_dynamic_limit(String dynamicLimit) {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"limit\": 0, \"dynamicLimit\": %s, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }".formatted(
                        dynamicLimit
                    )
                )
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(rateLimit.getLimit()).as("limit").isEqualTo(0L);
            softly.assertThat(rateLimit.getDynamic()).as("dynamic").isFalse();
        });
    }

    @Test
    void should_map_static_limit_written_as_an_integral_float() {
        planEntityV4.setFlows(
            List.of(v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": 10.0, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }"))
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull().extracting(TimePeriodConfiguration::getLimit).isEqualTo(10L);
    }

    @Test
    void should_rank_limits_above_the_int_range_without_truncating_them() {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": 4294967297, \"periodTime\": 1, \"periodTimeUnit\": \"DAYS\" } }"),
                v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": 1, \"periodTime\": 1, \"periodTimeUnit\": \"HOURS\" } }")
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit)
            .as("most restrictive rate limit: 1 per hour, not 4294967297 per day")
            .isNotNull()
            .extracting(TimePeriodConfiguration::getLimit)
            .isEqualTo(1L);
    }

    @Test
    void should_map_static_limit_written_as_a_numeric_string() {
        planEntityV4.setFlows(
            List.of(v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": \"10\", \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }"))
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(rateLimit.getLimit()).as("limit").isEqualTo(10L);
            softly.assertThat(rateLimit.getDynamic()).as("dynamic").isFalse();
        });
    }

    @Test
    void should_prefer_a_static_limit_over_a_dynamic_one() {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"dynamicLimit\": \"{#api.properties['ratelimit']}\", \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }"
                ),
                v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": 2, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }")
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(rateLimit.getLimit()).as("limit").isEqualTo(2L);
            softly.assertThat(rateLimit.getPeriodTime()).as("period time").isEqualTo(6);
            softly.assertThat(rateLimit.getPeriodTimeUnit()).as("period time unit").isEqualTo(PeriodTimeUnit.MINUTES);
            softly.assertThat(rateLimit.getDynamic()).as("dynamic").isFalse();
        });
    }

    @Test
    void should_return_a_dynamic_limit_when_no_static_limit_is_valid() {
        planEntityV4.setFlows(
            List.of(
                v4FlowWith(
                    RATE_LIMIT,
                    "{ \"rate\": { \"dynamicLimit\": \"{#api.properties['ratelimit']}\", \"periodTime\": 4, \"periodTimeUnit\": \"HOURS\" } }"
                ),
                v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": -1, \"periodTime\": 6, \"periodTimeUnit\": \"MINUTES\" } }")
            )
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertDynamicLimit(rateLimit, 4, PeriodTimeUnit.HOURS);
    }

    @Test
    void should_map_limit_without_period_when_period_time_unit_is_unknown() {
        planEntityV4.setFlows(
            List.of(v4FlowWith(RATE_LIMIT, "{ \"rate\": { \"limit\": 10, \"periodTime\": 6, \"periodTimeUnit\": \"minutes\" } }"))
        );

        var rateLimit = planMapper.convert(planEntityV4).getUsageConfiguration().getRateLimit();

        assertThat(rateLimit).as("rate limit").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(rateLimit.getLimit()).as("limit").isEqualTo(10L);
            softly.assertThat(rateLimit.getPeriodTime()).as("period time").isNull();
            softly.assertThat(rateLimit.getPeriodTimeUnit()).as("period time unit").isNull();
        });
    }

    @Test
    public void shouldMapNoRateLimitOrQuotaForNativePlan() {
        var nativePlanEntity = NativePlanEntity.builder()
            .id("native-plan-id")
            .name("native-plan-name")
            .validation(io.gravitee.rest.api.model.v4.plan.PlanValidationType.AUTO)
            .status(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED)
            .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type(PlanSecurityType.API_KEY.name()).build())
            .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
            .build();

        var responsePlan = planMapper.convert(nativePlanEntity);

        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        assertNull(responsePlan.getUsageConfiguration().getRateLimit());
        assertNull(responsePlan.getUsageConfiguration().getQuota());
    }

    @Test
    public void shouldMapMissingPeriodTimeForApiKeyPlan() {
        var step = new io.gravitee.definition.model.v4.flow.step.Step();
        step.setPolicy(RATE_LIMIT);
        step.setConfiguration("{ \"rate\": { \"limit\": 10 } }");
        step.setEnabled(true);

        var flow1 = new io.gravitee.definition.model.v4.flow.Flow();
        flow1.setRequest(List.of(step));
        flow1.setEnabled(true);

        planEntityV4.setFlows(List.of(flow1));

        Plan responsePlan = planMapper.convert(planEntityV4);
        assertNotNull(responsePlan);
        assertNotNull(responsePlan.getUsageConfiguration());
        var rateLimit = responsePlan.getUsageConfiguration().getRateLimit();
        assertNotNull(rateLimit);
        assertEquals(10L, rateLimit.getLimit());
        assertNull(rateLimit.getPeriodTime());
        assertNull(rateLimit.getPeriodTimeUnit());
    }

    private static io.gravitee.definition.model.v4.flow.Flow v4FlowWith(String policy, String configuration) {
        var step = new io.gravitee.definition.model.v4.flow.step.Step();
        step.setPolicy(policy);
        step.setConfiguration(configuration);
        step.setEnabled(true);

        var flow = new io.gravitee.definition.model.v4.flow.Flow();
        flow.setRequest(List.of(step));
        flow.setEnabled(true);
        return flow;
    }

    private static Flow v2FlowWith(String policy, String configuration) {
        var step = new Step();
        step.setPolicy(policy);
        step.setConfiguration(configuration);
        step.setEnabled(true);

        var flow = new Flow();
        flow.setPre(List.of(step));
        flow.setEnabled(true);
        return flow;
    }

    private static void assertDynamicLimit(TimePeriodConfiguration configuration, int periodTime, PeriodTimeUnit periodTimeUnit) {
        assertThat(configuration).as("usage configuration").isNotNull();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(configuration.getDynamic()).as("dynamic").isTrue();
            softly.assertThat(configuration.getLimit()).as("limit").isNull();
            softly.assertThat(configuration.getPeriodTime()).as("period time").isEqualTo(periodTime);
            softly.assertThat(configuration.getPeriodTimeUnit()).as("period time unit").isEqualTo(periodTimeUnit);
        });
    }

    private void preparePlanEntityV2() {
        planEntityV2 = new PlanEntity();

        planEntityV2.setApi(PLAN_API);
        planEntityV2.setCharacteristics(Arrays.asList(PLAN_CHARACTERISTIC));
        planEntityV2.setClosedAt(nowDate);
        planEntityV2.setCommentMessage(PLAN_COMMENT_MESSAGE);
        planEntityV2.setCommentRequired(true);
        planEntityV2.setCreatedAt(nowDate);
        planEntityV2.setDescription(PLAN_DESCRIPTION);
        planEntityV2.setExcludedGroups(Arrays.asList(PLAN_GROUP));
        planEntityV2.setId(PLAN_ID);
        planEntityV2.setName(PLAN_NAME);
        planEntityV2.setNeedRedeployAt(nowDate);
        planEntityV2.setOrder(1);

        Policy policy = new Policy();
        policy.setConfiguration(PLAN_RULE_POLICY_CONFIGURATION);
        policy.setName(PLAN_RULE_POLICY_NAME);
        Rule rule = new Rule();
        rule.setDescription(PLAN_RULE_DESCRIPTION);
        rule.setEnabled(true);
        rule.setMethods(new HashSet<HttpMethod>(Arrays.asList(HttpMethod.GET)));
        rule.setPolicy(policy);
        Map<String, List<Rule>> paths = new HashMap<>();
        paths.put(PLAN_PATH, Arrays.asList(rule));
        planEntityV2.setPaths(paths);

        planEntityV2.setPublishedAt(nowDate);
        planEntityV2.setSecurity(PlanSecurityType.API_KEY);
        planEntityV2.setSecurityDefinition(PLAN_SECURITY_DEFINITINON);
        planEntityV2.setSelectionRule(PLAN_SELECTION_RULE);
        planEntityV2.setStatus(PlanStatus.PUBLISHED);
        planEntityV2.setTags(new HashSet<String>(Arrays.asList(PLAN_TAG)));
        planEntityV2.setType(PlanType.API);
        planEntityV2.setUpdatedAt(nowDate);
        planEntityV2.setValidation(PlanValidationType.AUTO);
    }

    private void preparePlanEntityV4() {
        planEntityV4 = new io.gravitee.rest.api.model.v4.plan.PlanEntity();

        planEntityV4.setApiId(PLAN_API);
        planEntityV4.setCharacteristics(Arrays.asList(PLAN_CHARACTERISTIC));
        planEntityV4.setClosedAt(nowDate);
        planEntityV4.setCommentMessage(PLAN_COMMENT_MESSAGE);
        planEntityV4.setCommentRequired(true);
        planEntityV4.setCreatedAt(nowDate);
        planEntityV4.setDescription(PLAN_DESCRIPTION);
        planEntityV4.setExcludedGroups(Arrays.asList(PLAN_GROUP));
        planEntityV4.setId(PLAN_ID);
        planEntityV4.setName(PLAN_NAME);
        planEntityV4.setNeedRedeployAt(nowDate);
        planEntityV4.setOrder(1);
        planEntityV4.setMode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD);

        planEntityV4.setPublishedAt(nowDate);
        var planSecurity = new PlanSecurity();
        planSecurity.setConfiguration(PLAN_SECURITY_DEFINITINON);
        planSecurity.setType(PlanSecurityType.API_KEY.name());
        planEntityV4.setSecurity(planSecurity);
        planEntityV4.setStatus(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED);
        planEntityV4.setTags(new HashSet<String>(Arrays.asList(PLAN_TAG)));
        planEntityV4.setType(io.gravitee.rest.api.model.v4.plan.PlanType.API);
        planEntityV4.setUpdatedAt(nowDate);
        planEntityV4.setValidation(io.gravitee.rest.api.model.v4.plan.PlanValidationType.AUTO);
    }
}
