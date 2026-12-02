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

import static io.gravitee.repository.management.model.Api.AuditEvent.API_ROLLBACKED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.definition.model.ExecutionMode;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.RollbackApiEntity;
import io.gravitee.rest.api.service.ApiDuplicatorService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiService_RollbackTest {

    @InjectMocks
    private ApiServiceImpl apiService = new ApiServiceImpl();

    @Mock
    private AuditService auditService;

    @Mock
    private ApiDuplicatorService apiDuplicatorService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private ApiRepository apiRepository;

    @BeforeEach
    public void a_management_api() throws Exception {
        Api api = new Api();
        api.setOrigin("management");
        when(apiRepository.findById(anyString())).thenReturn(Optional.of(api));
    }

    @Test
    public void rollback_should_create_rollback_api_audit_log() {
        RollbackApiEntity rollbackApiEntity = new RollbackApiEntity();

        apiService.rollback(GraviteeContext.getExecutionContext(), "my-api-id", rollbackApiEntity);

        verify(auditService, times(1)).createApiAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(
                auditLogData ->
                    auditLogData.getEvent().equals(API_ROLLBACKED) &&
                    auditLogData.getOldValue() == null &&
                    auditLogData.getNewValue() == null
            ),
            eq("my-api-id")
        );
    }

    @Test
    public void rollback_should_import_api_using_apiduplicator_service() throws JsonProcessingException {
        RollbackApiEntity rollbackApiEntity = new RollbackApiEntity();
        when(objectMapper.writeValueAsString(rollbackApiEntity)).thenReturn("my-serialized-api");

        apiService.rollback(GraviteeContext.getExecutionContext(), "my-api-id", rollbackApiEntity);

        verify(apiDuplicatorService, times(1)).updateWithImportedDefinition(
            GraviteeContext.getExecutionContext(),
            "my-api-id",
            "my-serialized-api"
        );
    }

    @Test
    public void rollback_should_rollback_emulation_engine_flag() throws JsonProcessingException {
        RollbackApiEntity rollbackApiEntity = new RollbackApiEntity();
        rollbackApiEntity.setId("idtest");
        rollbackApiEntity.setName("nametest");
        rollbackApiEntity.setExecutionMode(ExecutionMode.V3);
        rollbackApiEntity.setDescription("descriptiontest");
        String mapperString = "{\"id\":\"idtest\",\"name\":\"nametest\",\"description\":\"descriptiontest\"}";
        when(objectMapper.writeValueAsString(rollbackApiEntity)).thenReturn(mapperString);
        ApiEntity apiEntityResult = new ApiEntity();
        apiEntityResult.setId("idtest");
        apiEntityResult.setName("nametest");
        apiEntityResult.setDescription("descriptiontest");
        apiEntityResult.setExecutionMode(ExecutionMode.V3);
        when(
            apiDuplicatorService.updateWithImportedDefinition(any(ExecutionContext.class), any(String.class), any(String.class))
        ).thenReturn(apiEntityResult);
        ApiEntity apiEntity = apiService.rollback(GraviteeContext.getExecutionContext(), "idtest", rollbackApiEntity);
        verify(apiDuplicatorService, times(1)).updateWithImportedDefinition(GraviteeContext.getExecutionContext(), "idtest", mapperString);
        assertEquals(apiEntityResult, apiEntity);
        assertEquals(apiEntity.getExecutionMode(), ExecutionMode.V3);
        assertEquals(apiEntity.getDescription(), "descriptiontest");
    }

    @Test
    public void rollback_should_refuse_an_api_managed_by_automation() throws Exception {
        Api api = new Api();
        api.setOrigin("kubernetes");
        when(apiRepository.findById("my-api-id")).thenReturn(Optional.of(api));

        InvalidDataException thrown = assertThrows(InvalidDataException.class, () ->
            apiService.rollback(GraviteeContext.getExecutionContext(), "my-api-id", new RollbackApiEntity())
        );

        assertTrue(thrown.getMessage().contains("Terraform"));
        verifyNoInteractions(auditService, apiDuplicatorService);
    }
}
