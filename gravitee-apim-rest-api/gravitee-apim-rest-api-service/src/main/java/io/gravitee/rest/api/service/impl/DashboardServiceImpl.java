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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.repository.management.model.Audit.AuditProperties.DASHBOARD;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_CREATED;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_DELETED;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_UPDATED;
import static io.gravitee.repository.management.model.DashboardType.API;
import static io.gravitee.repository.management.model.DashboardType.APPLICATION;
import static io.gravitee.repository.management.model.DashboardType.PLATFORM;
import static java.lang.String.format;
import static java.nio.charset.Charset.defaultCharset;
import static java.util.Comparator.comparing;
import static java.util.Comparator.comparingInt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.model.EndUserField;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.DashboardRepository;
import io.gravitee.repository.management.model.Dashboard;
import io.gravitee.repository.management.model.DashboardType;
import io.gravitee.rest.api.model.DashboardEntity;
import io.gravitee.rest.api.model.DashboardReferenceType;
import io.gravitee.rest.api.model.NewDashboardEntity;
import io.gravitee.rest.api.model.UpdateDashboardEntity;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.DashboardService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.DashboardNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import lombok.CustomLog;
import org.apache.commons.io.IOUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Azize ELAMRANI (azize at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class DashboardServiceImpl extends AbstractService implements DashboardService {

    private static final String DEFAULT_HOME_DASHBOARD_PATH = "/home.json";
    private static final ObjectMapper DEFINITION_MAPPER = new ObjectMapper();
    private static final List<String> REQUEST_DATA_FIELDS = List.of("type", "field", "aggs", "ranges");
    private static final String END_USER_WIDGET_REFUSAL =
        "Dashboard widgets grouping or histogramming on the end user (user) cannot be added or changed while the organization setting 'logging.user.displayed' is off: remove them or enable the setting";
    private static final String SUBHEAD = "subhead";
    static final String HIDDEN_END_USER_SUBHEAD =
        "End users are hidden: enable \"Display end user on API Logging\" in API Logging settings";

    @Value("${console.dashboards.path:${gravitee.home}/dashboards}")
    private String dashboardsPath;

    @Lazy
    @Autowired
    private DashboardRepository dashboardRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private EndUserDisplaySettingDomainService endUserDisplaySetting;

    @Override
    public List<DashboardEntity> findAll() {
        try {
            log.debug("Find all dashboards");
            return dashboardRepository
                .findAll()
                .stream()
                .map(this::convert)
                .sorted(comparingInt(DashboardEntity::getOrder))
                .sorted(comparing(DashboardEntity::getType))
                .toList();
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find all dashboards", ex);
        }
    }

    @Override
    public List<DashboardEntity> findAllByReference(DashboardReferenceType referenceType, String referenceId) {
        try {
            log.debug("Find all dashboards for {} - {}", referenceType, referenceId);
            return dashboardRepository
                .findByReference(referenceType.name(), referenceId)
                .stream()
                .map(this::convert)
                .sorted(comparingInt(DashboardEntity::getOrder))
                .sorted(comparing(DashboardEntity::getType))
                .toList();
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find all dashboards", ex);
        }
    }

    public List<DashboardEntity> findByReferenceAndType(
        DashboardReferenceType referenceType,
        String referenceId,
        final DashboardType type
    ) {
        try {
            log.debug("Find all dashboards by reference type");
            if (DashboardType.HOME.equals(type)) {
                DashboardEntity dashboard = new DashboardEntity();
                dashboard.setDefinition(this.getHomeDashboardDefinition());
                dashboard.setReferenceType(referenceType.name());
                dashboard.setEnabled(true);
                dashboard.setName("Home dashboard");
                dashboard.setReferenceId(referenceId);
                return Collections.singletonList(dashboard);
            } else {
                return dashboardRepository
                    .findByReferenceAndType(referenceType.name(), referenceId, type.name())
                    .stream()
                    .map(this::convert)
                    .toList();
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find all dashboards by reference type", ex);
        }
    }

    @Override
    public List<DashboardEntity> explainingHiddenEndUser(ExecutionContext executionContext, List<DashboardEntity> dashboards) {
        if (
            dashboards.stream().noneMatch(DashboardServiceImpl::holdsEndUserWidget) ||
            endUserDisplaySetting.isDisplayed(executionContext.getOrganizationId())
        ) {
            return dashboards;
        }
        return dashboards.stream().map(DashboardServiceImpl::explainingHiddenEndUser).toList();
    }

    private static boolean holdsEndUserWidget(DashboardEntity dashboard) {
        return widgets(dashboard.getId(), dashboard.getDefinition()).anyMatch(DashboardServiceImpl::namesEndUser);
    }

    private static DashboardEntity explainingHiddenEndUser(DashboardEntity dashboard) {
        var widgets = widgetList(dashboard.getId(), dashboard.getDefinition());
        if (widgets.isEmpty() || widgets.get().stream().noneMatch(DashboardServiceImpl::namesEndUser)) {
            return dashboard;
        }
        var explained = DEFINITION_MAPPER.createArrayNode();
        widgets
            .get()
            .forEach(widget ->
                explained.add(namesEndUser(widget) ? withSubhead(widget, TextNode.valueOf(HIDDEN_END_USER_SUBHEAD)) : widget)
            );
        return dashboard.toBuilder().definition(explained.toString()).build();
    }

    /**
     * While the organization does not display the end user, the dashboards are read with the subhead of their end-user
     * widgets rewritten, and the Console saves them back whole (the settings page to reorder or toggle, the editor after
     * its grid or table configuration rewrote positions, columns and sort order). That server text is never stored: an
     * end-user widget sent with it gets its stored subhead back, whatever the setting is by then. While the setting is
     * off, an end-user widget asking for new or other data than a stored one is refused. One left out of the update was
     * visible to the caller, so it is deleted.
     */
    private String withStoredEndUserSubheads(ExecutionContext executionContext, Dashboard existing, Dashboard incoming) {
        var sent = widgetList(incoming.getId(), incoming.getDefinition());
        if (sent.isEmpty() || sent.get().stream().noneMatch(DashboardServiceImpl::namesEndUser)) {
            return incoming.getDefinition();
        }
        var storedEndUser = widgets(existing.getId(), existing.getDefinition()).filter(DashboardServiceImpl::namesEndUser).toList();
        var storedData = storedEndUser.stream().map(DashboardServiceImpl::dataAskedFor).toList();
        var definition = DEFINITION_MAPPER.createArrayNode();
        for (var widget : sent.get()) {
            if (!namesEndUser(widget)) {
                definition.add(widget);
                continue;
            }
            var stored = storedData.indexOf(dataAskedFor(widget));
            if (stored < 0 && !endUserDisplaySetting.isDisplayed(executionContext.getOrganizationId())) {
                throw new InvalidQueryException(END_USER_WIDGET_REFUSAL, "observability.filter.end_user_not_displayed");
            }
            if (!HIDDEN_END_USER_SUBHEAD.equals(widget.path(SUBHEAD).asText(null))) {
                definition.add(widget);
                continue;
            }
            var storedSubhead = stored < 0 ? null : storedEndUser.get(stored).get(SUBHEAD);
            definition.add(withSubhead(widget, storedSubhead));
        }
        return definition.toString();
    }

    /** The widget with the given subhead, or with none when {@code subhead} is {@code null}. */
    private static JsonNode withSubhead(JsonNode widget, JsonNode subhead) {
        if (!widget.isObject()) {
            return widget;
        }
        var copy = widget.<ObjectNode>deepCopy();
        if (subhead == null) {
            copy.remove(SUBHEAD);
        } else {
            copy.set(SUBHEAD, subhead);
        }
        return copy;
    }

    /**
     * What an end-user widget asks the analytics for: its request type, field, aggregations and ranges. Its title, columns,
     * sort order, subhead, position and size, and the random {@code $uid} the Console adds, are presentation.
     */
    private static JsonNode dataAskedFor(JsonNode widget) {
        var request = widget.path("chart").path("request");
        var data = DEFINITION_MAPPER.createObjectNode();
        REQUEST_DATA_FIELDS.forEach(field -> data.set(field, request.path(field)));
        return data;
    }

    private static Stream<JsonNode> widgets(String dashboardId, String definition) {
        return widgetList(dashboardId, definition).stream().flatMap(List::stream);
    }

    /** The widgets of a definition, or nothing when it is not a JSON array of widgets. */
    private static Optional<List<JsonNode>> widgetList(String dashboardId, String definition) {
        if (definition == null) {
            return Optional.empty();
        }
        try {
            var widgets = DEFINITION_MAPPER.readTree(definition);
            return widgets.isArray() ? Optional.of(StreamSupport.stream(widgets.spliterator(), false).toList()) : Optional.empty();
        } catch (JsonProcessingException e) {
            log.warn("Dashboard {} has a definition that is not JSON: its widgets are not checked for the end user", dashboardId, e);
            return Optional.empty();
        }
    }

    /**
     * A widget whose request field, or one of whose {@code date_histo} aggregations ({@code aggs} such as
     * {@code field:user}, separated by {@code ;} or its encoded {@code %3B} as the Console writes them), is the end user.
     */
    private static boolean namesEndUser(JsonNode widget) {
        var request = widget.path("chart").path("request");
        var field = request.path("field");
        if (field.isTextual() && EndUserField.names(field.asText())) {
            return true;
        }
        var aggregations = request.path("aggs");
        return (
            aggregations.isTextual() &&
            Arrays.stream(aggregations.asText().split("(?i)%3B|[;,]"))
                .map(aggregation -> aggregation.substring(aggregation.indexOf(':') + 1).trim())
                .anyMatch(EndUserField::names)
        );
    }

    @Override
    public DashboardEntity findByReferenceAndId(DashboardReferenceType referenceType, String referenceId, String dashboardId) {
        try {
            log.debug("Find dashboard by ID: {}", dashboardId);
            return dashboardRepository
                .findByReferenceAndId(referenceType.name(), referenceId, dashboardId)
                .map(this::convert)
                .orElseThrow(() -> new DashboardNotFoundException(dashboardId));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find dashboard by ID", ex);
        }
    }

    @Override
    public DashboardEntity create(ExecutionContext executionContext, final NewDashboardEntity dashboardEntity) {
        try {
            final List<Dashboard> dashboards = dashboardRepository.findByReferenceAndType(
                dashboardEntity.getReferenceType().name(),
                executionContext.getEnvironmentId(),
                dashboardEntity.getType().name()
            );
            Dashboard dashboard = dashboardRepository.create(convert(dashboardEntity, dashboards));
            auditService.createAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(DASHBOARD, dashboard.getId()))
                    .event(DASHBOARD_CREATED)
                    .createdAt(dashboard.getCreatedAt())
                    .oldValue(null)
                    .newValue(dashboard)
                    .build()
            );
            return convert(dashboard);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurred while trying to create dashboard " + dashboardEntity, ex);
        }
    }

    @Override
    public void initialize(ExecutionContext executionContext) {
        createDashboardsOfType(executionContext, PLATFORM);
        createDashboardsOfType(executionContext, API);
        createDashboardsOfType(executionContext, APPLICATION);
    }

    private void createDashboardsOfType(ExecutionContext executionContext, final DashboardType referenceType) {
        log.info(
            "    No default {}'s dashboards for environment {}, creating default ones...",
            referenceType,
            executionContext.getEnvironmentId()
        );
        createDashboard(executionContext, referenceType, "Global");
        createDashboard(executionContext, referenceType, "Geo");
        createDashboard(executionContext, referenceType, "User");
        log.info("    Added default {}'s dashboards with success for environment {}", referenceType, executionContext.getEnvironmentId());
    }

    private void createDashboard(ExecutionContext executionContext, DashboardType type, String prefixName) {
        final NewDashboardEntity dashboard = NewDashboardEntity.builder()
            .name(prefixName + " dashboard")
            .referenceType(DashboardReferenceType.ENVIRONMENT)
            .referenceId(executionContext.getEnvironmentId())
            .type(io.gravitee.rest.api.model.DashboardType.valueOf(type.name()))
            .enabled(true)
            .build();
        final String filePath = format("/dashboards/%s_%s.json", type.name().toLowerCase(), prefixName.toLowerCase());
        try {
            dashboard.setDefinition(IOUtils.toString(this.getClass().getResourceAsStream(filePath), defaultCharset()));
        } catch (final Exception e) {
            log.error("Error while trying to create a dashboard from the definition path: " + filePath, e);
        }
        this.create(executionContext, dashboard);
    }

    @Override
    public DashboardEntity update(
        ExecutionContext executionContext,
        DashboardReferenceType referenceType,
        String referenceId,
        UpdateDashboardEntity dashboardEntity
    ) {
        try {
            final Dashboard existing = dashboardRepository
                .findByReferenceAndId(referenceType.name(), referenceId, dashboardEntity.getId())
                .orElseThrow(() -> new DashboardNotFoundException(dashboardEntity.getId()));
            final Dashboard dashboard = convert(existing, dashboardEntity);
            dashboard.setDefinition(withStoredEndUserSubheads(executionContext, existing, dashboard));
            final DashboardEntity savedDashboard;
            if (dashboard.getOrder() != existing.getOrder()) {
                savedDashboard = reorderAndSaveDashboards(referenceType, referenceId, dashboard, false);
            } else {
                savedDashboard = convert(dashboardRepository.update(dashboard));
            }
            auditService.createAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(DASHBOARD, dashboard.getId()))
                    .event(DASHBOARD_UPDATED)
                    .createdAt(new Date())
                    .oldValue(existing)
                    .newValue(dashboard)
                    .build()
            );
            return savedDashboard;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurred while trying to update dashboard " + dashboardEntity, ex);
        }
    }

    private String getHomeDashboardDefinition() {
        return this.getDefinition(dashboardsPath + DEFAULT_HOME_DASHBOARD_PATH);
    }

    private String getDefinition(String path) {
        try {
            ObjectMapper objectMapper = new ObjectMapper();
            String json = new String(Files.readAllBytes(new File(path).toPath()), defaultCharset());
            // Important for remove formatting (space, line break...)
            JsonNode jsonNode = objectMapper.readValue(json, JsonNode.class);
            return jsonNode.toString();
        } catch (IOException ex) {
            throw new TechnicalManagementException("Error while trying to load a dashboard from the definition path: " + path, ex);
        }
    }

    private DashboardEntity reorderAndSaveDashboards(
        final DashboardReferenceType dashboardReferenceType,
        final String referenceId,
        final Dashboard dashboardToReorder,
        final boolean deleted
    ) throws TechnicalException {
        final Collection<Dashboard> dashboards = dashboardRepository.findByReferenceAndType(
            dashboardReferenceType.name(),
            referenceId,
            dashboardToReorder.getType()
        );
        final Dashboard[] dashboardsToReorder = dashboards
            .stream()
            .filter(d -> !Objects.equals(d.getId(), dashboardToReorder.getId()))
            .toArray(Dashboard[]::new);
        if (dashboardToReorder.getOrder() < 1) {
            dashboardToReorder.setOrder(1);
        } else if (dashboardToReorder.getOrder() > dashboardsToReorder.length + 1) {
            dashboardToReorder.setOrder(dashboardsToReorder.length + 1);
        }
        try {
            for (int i = 0; i < dashboardsToReorder.length; i++) {
                int newOrder = (deleted || (i + 1) < dashboardToReorder.getOrder()) ? (i + 1) : (i + 2);
                if (dashboardsToReorder[i].getOrder() != newOrder) {
                    dashboardsToReorder[i].setOrder(newOrder);
                    dashboardRepository.update(dashboardsToReorder[i]);
                }
            }
            if (deleted) {
                return null;
            }
            return convert(dashboardRepository.update(dashboardToReorder));
        } catch (final TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to update dashboard " + dashboardToReorder.getId(), ex);
        }
    }

    @Override
    public void delete(
        ExecutionContext executionContext,
        DashboardReferenceType referenceType,
        String referenceId,
        final String dashboardId
    ) {
        try {
            Optional<Dashboard> dashboardOptional = dashboardRepository.findByReferenceAndId(
                referenceType.name(),
                referenceId,
                dashboardId
            );
            if (dashboardOptional.isPresent()) {
                dashboardRepository.delete(dashboardId);
                reorderAndSaveDashboards(referenceType, referenceId, dashboardOptional.get(), true);
                auditService.createAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(Collections.singletonMap(DASHBOARD, dashboardId))
                        .event(DASHBOARD_DELETED)
                        .createdAt(new Date())
                        .oldValue(null)
                        .newValue(dashboardOptional.get())
                        .build()
                );
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete dashboard " + dashboardId, ex);
        }
    }

    private Dashboard convert(final NewDashboardEntity dashboardEntity, final List<Dashboard> dashboards) {
        final Dashboard dashboard = new Dashboard();
        dashboard.setId(UuidString.generateRandom());
        dashboard.setReferenceId(dashboardEntity.getReferenceId());
        dashboard.setReferenceType(dashboardEntity.getReferenceType().name());
        dashboard.setType(dashboardEntity.getType().name());
        dashboard.setName(dashboardEntity.getName());
        dashboard.setQueryFilter(dashboardEntity.getQueryFilter());
        dashboard.setEnabled(dashboardEntity.isEnabled());
        dashboard.setDefinition(dashboardEntity.getDefinition());
        if (dashboards == null || dashboards.isEmpty()) {
            dashboard.setOrder(1);
        } else {
            dashboard.setOrder(dashboards.stream().max(comparingInt(Dashboard::getOrder)).map(Dashboard::getOrder).get() + 1);
        }
        final Date now = new Date();
        dashboard.setCreatedAt(now);
        dashboard.setUpdatedAt(now);
        return dashboard;
    }

    private Dashboard convert(final Dashboard existing, final UpdateDashboardEntity dashboardEntity) {
        final Dashboard dashboard = new Dashboard();
        dashboard.setId(dashboardEntity.getId());
        // The reference of the body is ignored: a dashboard stays in the environment it was found in.
        dashboard.setReferenceId(existing.getReferenceId());
        dashboard.setReferenceType(existing.getReferenceType());
        dashboard.setType(dashboardEntity.getType().name());
        dashboard.setName(dashboardEntity.getName());
        dashboard.setQueryFilter(dashboardEntity.getQueryFilter());
        dashboard.setOrder(dashboardEntity.getOrder());
        dashboard.setEnabled(dashboardEntity.isEnabled());
        dashboard.setDefinition(dashboardEntity.getDefinition());
        dashboard.setUpdatedAt(new Date());
        return dashboard;
    }

    private DashboardEntity convert(final Dashboard dashboard) {
        final DashboardEntity dashboardEntity = new DashboardEntity();
        dashboardEntity.setId(dashboard.getId());
        dashboardEntity.setReferenceId(dashboard.getReferenceId());
        dashboardEntity.setReferenceType(dashboard.getReferenceType());
        dashboardEntity.setType(dashboard.getType());
        dashboardEntity.setName(dashboard.getName());
        dashboardEntity.setQueryFilter(dashboard.getQueryFilter());
        dashboardEntity.setOrder(dashboard.getOrder());
        dashboardEntity.setEnabled(dashboard.isEnabled());
        dashboardEntity.setDefinition(dashboard.getDefinition());
        dashboardEntity.setCreatedAt(dashboard.getCreatedAt());
        dashboardEntity.setUpdatedAt(dashboard.getUpdatedAt());
        return dashboardEntity;
    }
}
