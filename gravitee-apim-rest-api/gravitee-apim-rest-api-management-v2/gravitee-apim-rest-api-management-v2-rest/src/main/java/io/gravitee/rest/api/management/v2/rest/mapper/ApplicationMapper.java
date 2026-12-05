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
package io.gravitee.rest.api.management.v2.rest.mapper;

import io.gravitee.apim.core.application.model.crd.ApplicationCRDSpec;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCRDSettings;
import io.gravitee.rest.api.management.v2.rest.model.BaseApplication;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import java.util.Collection;
import java.util.List;
import org.mapstruct.IterableMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.factory.Mappers;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@Mapper(uses = { DateMapper.class, CollectionFactory.class })
public interface ApplicationMapper {
    ApplicationMapper INSTANCE = Mappers.getMapper(ApplicationMapper.class);

    @Named("baseApplication")
    BaseApplication mapToBaseApplication(ApplicationListItem applicationListItem);

    @IterableMapping(qualifiedByName = "baseApplication")
    List<BaseApplication> mapToBaseApplicationList(Collection<ApplicationListItem> applications);

    @Named("subscriptionApplication")
    @Mapping(target = "clientId", source = ".", qualifiedByName = "toClientId")
    BaseApplication mapToSubscriptionApplication(ApplicationListItem applicationListItem);

    @IterableMapping(qualifiedByName = "subscriptionApplication")
    List<BaseApplication> mapToSubscriptionApplicationList(Collection<ApplicationListItem> applications);

    @Named("toClientId")
    default String toClientId(ApplicationListItem application) {
        if (application == null || application.getSettings() == null) {
            return null;
        }
        String clientId = clientIdForType(application.getType(), application.getSettings());
        return clientId == null || clientId.isBlank() ? null : clientId;
    }

    private static String clientIdForType(String type, ApplicationSettings settings) {
        if (ApplicationType.AGENT.name().equals(type)) {
            return settings.getAgent() == null ? null : settings.getAgent().getClientId();
        }
        if (ApplicationType.SIMPLE.name().equals(type)) {
            return settings.getApp() == null ? null : settings.getApp().getClientId();
        }
        return settings.getOauth() == null ? null : settings.getOauth().getClientId();
    }

    @Mapping(target = "picture", source = "pictureUrl")
    @Mapping(target = "disableMembershipNotifications", expression = "java(!spec.isNotifyMembers())")
    ApplicationCRDSpec map(io.gravitee.rest.api.management.v2.rest.model.ApplicationCRDSpec spec);

    @Mapping(source = "content", target = "certificate")
    CreateClientCertificate map(ApplicationCRDSettings.ClientCertificateCRD crd);
}
