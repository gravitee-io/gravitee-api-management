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
package inmemory;

import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.access_point.query_service.AccessPointQueryService;
import io.gravitee.rest.api.service.common.ReferenceContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public class AccessPointQueryServiceInMemory implements AccessPointQueryService, InMemoryAlternative<AccessPoint> {

    final ArrayList<AccessPoint> storage = new ArrayList<>();

    @Override
    public Optional<ReferenceContext> getReferenceContext(String host) {
        return storage
            .stream()
            .filter(accessPoint -> accessPoint.getHost().equals(host))
            .findFirst()
            .map(accessPoint ->
                ReferenceContext.builder()
                    .referenceId(accessPoint.getReferenceId())
                    .referenceType(ReferenceContext.Type.valueOf(accessPoint.getReferenceType().name()))
                    .build()
            );
    }

    @Override
    public List<AccessPoint> getConsoleAccessPoints() {
        return List.of();
    }

    @Override
    public List<AccessPoint> getConsoleAccessPoints(final String organizationId) {
        return List.of();
    }

    @Override
    public AccessPoint getConsoleAccessPoint(final String organizationId) {
        return null;
    }

    @Override
    public AccessPoint getConsoleApiAccessPoint(final String organizationId) {
        return null;
    }

    @Override
    public List<AccessPoint> getPortalAccessPoints() {
        return List.of();
    }

    @Override
    public List<AccessPoint> getPortalAccessPoints(final String environmentId) {
        return List.of();
    }

    @Override
    public AccessPoint getPortalAccessPoint(final String environmentId) {
        return null;
    }

    @Override
    public AccessPoint getPortalApiAccessPoint(final String environmentId) {
        return null;
    }

    @Override
    public List<AccessPoint> getGatewayAccessPoints(final String environmentId) {
        return List.of();
    }

    @Override
    public List<AccessPoint> getKafkaGatewayAccessPoints(String environmentId) {
        return List.of();
    }

    @Override
    public List<AccessPoint> getGammaConsoleAccessPoints() {
        return List.of();
    }

    @Override
    public List<AccessPoint> getGammaConsoleAccessPoints(final String organizationId) {
        return List.of();
    }

    @Override
    public AccessPoint getGammaConsoleAccessPoint(final String organizationId) {
        return null;
    }

    @Override
    public AccessPoint getGammaApiAccessPoint(final String organizationId) {
        return null;
    }

    @Override
    public List<AccessPoint> getPortalInstanceAccessPoints() {
        return portalInstances().toList();
    }

    @Override
    public List<AccessPoint> getPortalInstanceAccessPoints(final String environmentId) {
        return portalInstances()
            .filter(accessPoint -> environmentId.equals(accessPoint.getReferenceId()))
            .toList();
    }

    @Override
    public List<AccessPoint> findPortalInstancesByHost(final String host) {
        return portalInstances()
            .filter(accessPoint -> host.equals(accessPoint.getHost()))
            .toList();
    }

    @Override
    public List<AccessPoint> findPortalUiByHost(String host) {
        return findByHost(host)
            .stream()
            .filter(point -> point.getTarget() == AccessPoint.Target.PORTAL || point.getTarget() == AccessPoint.Target.PORTAL_INSTANCE)
            .toList();
    }

    @Override
    public List<AccessPoint> findByHost(final String host) {
        return storage
            .stream()
            .filter(accessPoint -> host.equals(accessPoint.getHost()))
            .toList();
    }

    @Override
    public void initWith(List<AccessPoint> items) {
        storage.clear();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<AccessPoint> storage() {
        return Collections.unmodifiableList(storage);
    }

    private Stream<AccessPoint> portalInstances() {
        return storage.stream().filter(accessPoint -> accessPoint.getTarget() == AccessPoint.Target.PORTAL_INSTANCE);
    }
}
