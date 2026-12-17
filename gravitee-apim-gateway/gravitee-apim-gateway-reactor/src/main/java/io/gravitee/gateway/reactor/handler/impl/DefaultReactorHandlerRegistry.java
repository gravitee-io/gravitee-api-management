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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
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
     * exactly one side, so each candidate is only compared with the reactables of the opposite set. Both are only
     * written inside a compute() on {@link #reactables}, so they follow it for every reactable.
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

        // compute() so concurrent register() calls for the same reactable cannot lose an entry
        // (get -> mutate -> put would let one thread overwrite the other's addition).
        reactables.compute(reactable, (key, previous) -> {
            var copy = previous == null ? new ArrayList<ReactableAcceptors>() : new ArrayList<>(previous);
            copy.add(new ReactableAcceptors(handler, handlerAcceptors));
            index(key, copy);
            return copy;
        });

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
                var otherReactableAcceptors = reactables.get(other);
                if (other.equals(reactable) || otherReactableAcceptors == null) {
                    continue;
                }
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
            if (!overlapped.isEmpty()) {
                logHostCoverage(reactable, candidate, overlapped);
            }
        });
    }

    /** Called inside a compute() on {@link #reactables}, with the reactable's acceptor list as it is being stored. */
    private void index(Reactable reactable, List<ReactableAcceptors> current) {
        boolean anyWithHost = false;
        boolean anyWithoutHost = false;
        for (ReactableAcceptors reactableAcceptors : current) {
            for (Acceptor<?> acceptor : reactableAcceptors.acceptors) {
                if (acceptor instanceof HttpAcceptor httpAcceptor) {
                    if (hasHost(httpAcceptor)) {
                        anyWithHost = true;
                    } else {
                        anyWithoutHost = true;
                    }
                }
            }
        }
        if (anyWithHost) {
            withHost.add(reactable);
        } else {
            withHost.remove(reactable);
        }
        if (anyWithoutHost) {
            withoutHost.add(reactable);
        } else {
            withoutHost.remove(reactable);
        }
    }

    /** Removes the reactable's entry atomically and returns it, null when another caller claimed it first. */
    private List<ReactableAcceptors> claim(Reactable reactable) {
        var claimed = new ArrayList<List<ReactableAcceptors>>(1);
        reactables.computeIfPresent(reactable, (key, current) -> {
            claimed.add(current);
            withHost.remove(key);
            withoutHost.remove(key);
            return null;
        });
        return claimed.isEmpty() ? null : claimed.get(0);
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
                List<ReactableAcceptors> previousReactableAcceptors = claim(reactable);

                // Register the new handler before removing the previous http acceptor to avoid 404, especially on high throughput.
                newReactorHandlers.forEach(reactorHandler -> register(reactable, reactorHandler));

                // Null when a concurrent update()/remove() claimed the entry first
                if (previousReactableAcceptors != null) {
                    removeAcceptors(reactable, previousReactableAcceptors);
                }
            }
        } else {
            create(reactable);
        }
    }

    @Override
    public void remove(Reactable reactable) {
        // Claim the entry atomically before unregistering anything: register() replaces the
        // value copy-on-write, so a get-then-remove sequence could capture a stale list and
        // discard a concurrently registered handler without ever unregistering its acceptors.
        final List<ReactableAcceptors> reactableAcceptors = claim(reactable);
        removeClaimedAcceptors(reactable, reactableAcceptors);
    }

    @Override
    public void clear() {
        // Same atomic-claim pattern as remove(): map.remove(key) returns the current value,
        // where iterating entries could observe one made stale by a concurrent register().
        for (Reactable reactable : reactables.keySet()) {
            removeClaimedAcceptors(reactable, claim(reactable));
        }
    }

    @Override
    public boolean contains(Reactable reactable) {
        return reactables.containsKey(reactable);
    }

    private void removeClaimedAcceptors(final Reactable reactable, final List<ReactableAcceptors> reactableAcceptors) {
        if (reactableAcceptors != null) {
            try {
                removeAcceptors(reactable, reactableAcceptors);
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
