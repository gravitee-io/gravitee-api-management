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
package io.gravitee.repository.mongodb.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.repository.mongodb.management.internal.livesession.LiveSessionMongoRepository;
import io.gravitee.repository.mongodb.management.internal.model.LiveSessionMongo;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.UpdateDefinition;

/** A rename sets the name alone: a stop stored between the read of the session and this write is kept. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
class MongoLiveSessionNameWriteTest {

    @Mock
    private LiveSessionMongoRepository internalRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    private MongoLiveSessionRepository repository;

    @BeforeEach
    void set_up() {
        repository = new MongoLiveSessionRepository(internalRepository, Mappers.getMapper(GraviteeMapper.class), mongoTemplate);
    }

    @Test
    void should_set_only_the_name_of_the_session_of_that_id() throws Exception {
        // Given
        var renamed = new LiveSessionMongo();
        renamed.setId("session-1");
        renamed.setName("Renamed");
        when(
            mongoTemplate.findAndModify(
                any(Query.class),
                any(UpdateDefinition.class),
                any(FindAndModifyOptions.class),
                eq(LiveSessionMongo.class)
            )
        ).thenReturn(renamed);

        // When
        repository.updateName("session-1", "Renamed");

        // Then
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(UpdateDefinition.class);
        verify(mongoTemplate).findAndModify(query.capture(), update.capture(), any(FindAndModifyOptions.class), eq(LiveSessionMongo.class));
        assertThat(query.getValue().getQueryObject()).isEqualTo(new Document("_id", "session-1"));
        assertThat(update.getValue().getUpdateObject()).isEqualTo(new Document("$set", new Document("name", "Renamed")));
        verifyNoMoreInteractions(mongoTemplate);
        verifyNoInteractions(internalRepository);
    }
}
