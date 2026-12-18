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
package io.gravitee.gateway.reactor.handler.impl;

import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactoryManager;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.reactor.handler.Acceptor;
import io.gravitee.gateway.reactor.handler.HttpAcceptor;
import io.gravitee.gateway.reactor.handler.ReactorHandler;
import io.gravitee.gateway.reactor.handler.ReactorHandlerRegistry;
import io.gravitee.gateway.reactor.handler.http.AccessPointHttpAcceptor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@Slf4j
@RequiredArgsConstructor
public class DefaultReactorHandlerRegistry implements ReactorHandlerRegistry {

    private final ReactorFactoryManager reactorFactoryManager;
    private final Map<Reactable, List<ReactableAcceptors>> reactables = new ConcurrentHashMap<>();
    private final Map<Class<? extends Acceptor<?>>, List<Acceptor<?>>> acceptors = new ConcurrentHashMap<>();
    private final Map<Class<? extends Acceptor<?>>, Class<? extends Acceptor<?>>> acceptorsClassMapping = new ConcurrentHashMap<>();
    private static final String ANY_HOST = "*";

    private final Set<String> warnedOverlaps = ConcurrentHashMap.newKeySet();
    /**
     * Reactables holding at least one HTTP acceptor with a host, and at least one without. An overlap needs a host on
     * exactly one side, so each candidate is only compared with the reactables of the opposite set. Both are written
     * next to {@link #reactables}: {@link #index} where an entry is stored, {@link #forget} where one is removed.
     */
    private final Set<Reactable> withHost = ConcurrentHashMap.newKeySet();
    private final Set<Reactable> withoutHost = ConcurrentHashMap.newKeySet();

    @Override
    public void create(Reactable reactable) {
        log.debug("Creating a new handler for {}", reactable);

        List<ReactorHandler> reactorHandlers = prepare(reactable);
        if (!reactorHandlers.isEmpty()) {
            reactorHandlers.forEach(reactorHandler -> register(reactable, reactorHandler));
        }
    }

    private List<ReactorHandler> prepare(Reactable reactable) {
        log.debug("Preparing a new reactor handler for: {}", reactable);
        List<ReactorHandler> reactorHandlers = reactorFactoryManager.create(reactable);
        List<ReactorHandler> startedReactorHandlers = new ArrayList<>();
        if (reactorHandlers != null) {
            reactorHandlers.forEach(reactorHandler -> {
                try {
                    reactorHandler.start();
                    startedReactorHandlers.add(reactorHandler);
                } catch (Exception ex) {
                    log.error("Unable to start the new reactor handler: " + reactorHandler, ex);
                }
            });
        }

        return startedReactorHandlers;
    }

    private void register(Reactable reactable, ReactorHandler handler) {
        log.debug("Registering a new handler: {}", handler);

        // Associate the handler to the acceptors
        List<Acceptor<?>> handlerAcceptors = handler.acceptors();

        List<ReactableAcceptors> reactableAcceptors = reactables.getOrDefault(reactable, new ArrayList<>());
        reactableAcceptors.add(new ReactableAcceptors(handler, handlerAcceptors));
        reactables.put(reactable, reactableAcceptors);
        index(reactable, handlerAcceptors);

        warnOnHostCoverage(reactable, handlerAcceptors);
        registerAcceptors(handlerAcceptors);
    }

    /**
     * Acceptors with a host are tried before host-less ones, so an overlap between the two across APIs sends part of
     * one API's traffic to the other. Management refuses new overlaps; this surfaces those deployed before it did,
     * once per pair so that redeployments of either API do not repeat it.
     */
    private void warnOnHostCoverage(Reactable reactable, List<Acceptor<?>> newAcceptors) {
        var newHttpAcceptors = httpAcceptors(newAcceptors);
        if (newHttpAcceptors.isEmpty()) {
            return;
        }
        newHttpAcceptors.forEach(candidate -> {
            var overlapped = new ArrayList<String>();
            for (Reactable other : hasHost(candidate) ? withoutHost : withHost) {
                // Null when that reactable leaves the registry while this scan runs.
                var otherReactableAcceptors = reactables.get(other);
                if (!other.equals(reactable) && otherReactableAcceptors != null) {
                    collectOverlaps(reactable, candidate, other, otherReactableAcceptors, overlapped);
                }
            }
            if (!overlapped.isEmpty()) {
                logHostCoverage(reactable, candidate, overlapped);
            }
        });
    }

    private void collectOverlaps(
        Reactable reactable,
        HttpAcceptor candidate,
        Reactable other,
        List<ReactableAcceptors> otherReactableAcceptors,
        List<String> overlapped
    ) {
        for (ReactableAcceptors reactableAcceptors : otherReactableAcceptors) {
            for (Acceptor<?> acceptor : reactableAcceptors.acceptors) {
                if (acceptor instanceof HttpAcceptor existing && overlapAcrossHost(candidate, existing)) {
                    var described = describe(other, existing);
                    if (warnedOverlaps.add(pairKey(describe(reactable, candidate), described))) {
                        overlapped.add(described);
                    }
                }
            }
        }
    }

    /**
     * Called from {@link #register} once the entry is stored. A reactable's acceptors only grow until its entry is
     * removed, which also drops it from both sets through {@link #forget}, so this only ever adds.
     */
    private void index(Reactable reactable, List<Acceptor<?>> handlerAcceptors) {
        for (Acceptor<?> acceptor : handlerAcceptors) {
            if (acceptor instanceof HttpAcceptor httpAcceptor) {
                (hasHost(httpAcceptor) ? withHost : withoutHost).add(reactable);
            }
        }
    }

    /** Drops the reactable from both sets, wherever its entry leaves {@link #reactables}. */
    private void forget(Reactable reactable) {
        withHost.remove(reactable);
        withoutHost.remove(reactable);
    }

    private static String pairKey(String first, String second) {
        return first.compareTo(second) < 0 ? first + " <> " + second : second + " <> " + first;
    }

    private static List<HttpAcceptor> httpAcceptors(List<? extends Acceptor<?>> acceptors) {
        return acceptors.stream().filter(HttpAcceptor.class::isInstance).map(HttpAcceptor.class::cast).toList();
    }

    private static boolean overlapAcrossHost(HttpAcceptor first, HttpAcceptor second) {
        return (
            hasHost(first) != hasHost(second) &&
            (first.path().startsWith(second.path()) || second.path().startsWith(first.path())) &&
            servedOnACommonHost(first, second)
        );
    }

    /** A host-less path is served on the access point hosts of its environment when there are any, else on every host. */
    private static boolean servedOnACommonHost(HttpAcceptor first, HttpAcceptor second) {
        var firstHosts = servedHosts(first);
        var secondHosts = servedHosts(second);
        if (firstHosts.contains(ANY_HOST) || secondHosts.contains(ANY_HOST)) {
            return true;
        }
        return firstHosts.stream().anyMatch(secondHosts::contains);
    }

    private static Set<String> servedHosts(HttpAcceptor acceptor) {
        var served = acceptor instanceof AccessPointHttpAcceptor accessPointAcceptor
            ? accessPointAcceptor.innerHttpsAcceptors()
            : List.of(acceptor);
        return served
            .stream()
            .map(HttpAcceptor::host)
            .map(host -> host == null || host.isEmpty() ? ANY_HOST : host.toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    }

    /** An access point acceptor reports the host of its access point, but the path it serves was declared without one. */
    private static boolean hasHost(HttpAcceptor acceptor) {
        return !(acceptor instanceof AccessPointHttpAcceptor) && acceptor.host() != null && !acceptor.host().isEmpty();
    }

    private static void logHostCoverage(Reactable reactable, HttpAcceptor acceptor, List<String> overlapped) {
        if (hasHost(acceptor)) {
            log.warn(
                "{} is matched before the host-less paths it overlaps, which lose the requests to host [{}] that match both: {}",
                describe(reactable, acceptor),
                acceptor.host(),
                overlapped
            );
        } else {
            log.warn(
                "{} loses the requests that match both paths to the host-scoped paths it overlaps: {}",
                describe(reactable, acceptor),
                overlapped
            );
        }
    }

    private static String describe(Reactable reactable, HttpAcceptor acceptor) {
        var api = reactable instanceof ReactableApi<?> reactableApi ? reactableApi.getId() : String.valueOf(reactable);
        return hasHost(acceptor)
            ? "API [" + api + "] host [" + acceptor.host() + "] path [" + acceptor.path() + "]"
            : "API [" + api + "] path [" + acceptor.path() + "]";
    }

    @Override
    public void update(Reactable reactable) {
        log.debug("Updating handler for: {}", reactable);

        List<ReactableAcceptors> reactableAcceptors = reactables.get(reactable);

        if (reactableAcceptors != null && !reactableAcceptors.isEmpty()) {
            if (log.isDebugEnabled()) {
                reactableAcceptors.forEach(reactableHttpAcceptor -> {
                    log.debug("Handler is already deployed: {}", reactableHttpAcceptor.handler);
                });
            }

            List<ReactorHandler> newReactorHandlers = prepare(reactable);

            // Do not update handler if the new ones are not correctly initialized
            if (!newReactorHandlers.isEmpty()) {
                // Remove any handlers for the current reactable
                List<ReactableAcceptors> previousReactableAcceptors = reactables.remove(reactable);
                forget(reactable);

                // Register the new handler before removing the previous http acceptor to avoid 404, especially on high throughput.
                newReactorHandlers.forEach(reactorHandler -> register(reactable, reactorHandler));

                removeAcceptors(reactable, previousReactableAcceptors);
            }
        } else {
            create(reactable);
        }
    }

    @Override
    public void remove(Reactable reactable) {
        final List<ReactableAcceptors> reactableAcceptors = reactables.get(reactable);
        removeAcceptors(reactable, reactableAcceptors, true);
    }

    @Override
    public void clear() {
        Iterator<Map.Entry<Reactable, List<ReactableAcceptors>>> reactableIte = reactables.entrySet().iterator();
        while (reactableIte.hasNext()) {
            final Map.Entry<Reactable, List<ReactableAcceptors>> next = reactableIte.next();
            removeAcceptors(next.getKey(), next.getValue(), false);
            reactableIte.remove();
            forget(next.getKey());
        }
    }

    @Override
    public boolean contains(Reactable reactable) {
        return reactables.containsKey(reactable);
    }

    private void removeAcceptors(
        final Reactable reactable,
        final List<ReactableAcceptors> reactableAcceptors,
        final boolean removeReactable
    ) {
        if (reactableAcceptors != null) {
            try {
                removeAcceptors(reactable, reactableAcceptors);

                if (removeReactable) {
                    reactables.remove(reactable);
                    forget(reactable);
                }
                log.debug("Handler has been unregistered from the proxy");
            } catch (Exception e) {
                log.error("Unable to un-register handler", e);
            }
        }
    }

    private void removeAcceptors(final Reactable reactable, final List<ReactableAcceptors> reactableAcceptors) {
        // Remove the http acceptors before stopping the handler to avoid 500 errors.
        List<? extends Acceptor<?>> handlersAcceptors = reactableAcceptors
            .stream()
            .flatMap(reactableAcceptor -> reactableAcceptor.acceptors.stream())
            .toList();

        unregisterAcceptors(handlersAcceptors);

        reactableAcceptors.forEach(reactableHttpAcceptor -> {
            try {
                log.debug("Stopping previous handler for: {}", reactable);
                reactableHttpAcceptor.handler.stop();
            } catch (Exception ex) {
                log.error("Unable to stop handler", ex);
            }
        });
    }

    @Override
    public <T extends Acceptor<T>> Collection<T> getAcceptors(Class<T> acceptorType) {
        Collection<T> acceptorsType = (Collection<T>) acceptors.get(acceptorType);

        if (acceptorsType == null) {
            return Collections.emptyList();
        }

        return acceptorsType;
    }

    private Class<? extends Acceptor<?>> resolve(Class<? extends Acceptor> acceptor) {
        return acceptorsClassMapping.computeIfAbsent((Class<? extends Acceptor<?>>) acceptor, aClass -> {
            Class<?>[] acceptorClasses = aClass.getInterfaces();
            for (Class<?> acceptorClass : acceptorClasses) {
                if (Acceptor.class.isAssignableFrom(acceptorClass)) {
                    return (Class<? extends Acceptor<?>>) acceptorClass;
                }
            }

            return null;
        });
    }

    private void registerAcceptors(List<? extends Acceptor<?>> newAcceptors) {
        if (!newAcceptors.isEmpty()) {
            synchronized (this) {
                newAcceptors.forEach(acceptor -> {
                    Class<? extends Acceptor<?>> acceptorType = resolve(acceptor.getClass());
                    if (acceptorType != null) {
                        acceptors.compute(acceptorType, (k, v) -> {
                            var copy = v == null ? new ArrayList<Acceptor<?>>() : new ArrayList<>(v);
                            copy.add(acceptor);
                            copy.sort(null);
                            return Collections.unmodifiableList(copy);
                        });
                    }
                });
            }
        }
    }

    private void unregisterAcceptors(List<? extends Acceptor<?>> previousAcceptors) {
        if (!previousAcceptors.isEmpty()) {
            synchronized (this) {
                previousAcceptors.forEach(acceptor -> {
                    Class<? extends Acceptor<?>> acceptorType = resolve(acceptor.getClass());
                    if (acceptorType != null) {
                        acceptors.computeIfPresent(acceptorType, (k, v) -> {
                            var copy = new ArrayList<>(v);
                            copy.remove(acceptor);
                            acceptor.clear();
                            if (!copy.isEmpty()) {
                                copy.sort(null);
                                return Collections.unmodifiableList(copy);
                            } else {
                                return null;
                            }
                        });
                    }
                });
            }
        }
    }

    private record ReactableAcceptors(ReactorHandler handler, List<Acceptor<?>> acceptors) {}
}
