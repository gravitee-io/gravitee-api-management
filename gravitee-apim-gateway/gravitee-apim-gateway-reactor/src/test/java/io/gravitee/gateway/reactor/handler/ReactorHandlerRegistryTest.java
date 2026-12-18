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
package io.gravitee.gateway.reactor.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactoryManager;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.handler.impl.DefaultReactorHandlerRegistry;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class ReactorHandlerRegistryTest {

    @InjectMocks
    private DefaultReactorHandlerRegistry reactorHandlerRegistry;

    @Mock
    private ReactorFactoryManager reactorHandlerFactoryManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void shouldHaveOneHttpAcceptor() {
        Reactable reactable = createReactable("reactable1");

        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));

        reactorHandlerRegistry.create(reactable);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(1, httpAcceptorHandlers.size());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoHttpAcceptors_singleReactable() {
        Reactable reactable = createReactable("reactable1");

        ReactorHandler handler = createReactorHandler(
            new OverlappingHttpAcceptor("/products/v1"),
            new OverlappingHttpAcceptor("/products/v2")
        );
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));

        reactorHandlerRegistry.create(reactable);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        assertEntryPoint(null, "/products/v2/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/products/v1/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoHttpAcceptors_singleReactable_withVirtualHost() {
        Reactable reactable = createReactable("reactable1");

        ReactorHandler handler = createReactorHandler(
            new DefaultHttpAcceptor("/products/v1"),
            new DefaultHttpAcceptor("api.gravitee.io", "/products/v2")
        );
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));

        reactorHandlerRegistry.create(reactable);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        assertEntryPoint("api.gravitee.io", "/products/v2/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/products/v1/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoHttpAcceptors_duplicateContextPath() {
        Reactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Reactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));

        reactorHandlerRegistry.create(reactable2);

        Assert.assertEquals(2, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoEntrypoints() {
        Reactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Reactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler("/products");
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        Assert.assertEquals(2, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());

        // Paths are sorted in natural order so "/" takes priority over "/products".
        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/products/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoHttpAcceptors_duplicateContextPath_withVirtualHost() {
        Reactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Reactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler("api.gravitee.io", "/");
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        // Paths "/" are equivalent but virtualhost takes priority over simple path.
        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        final HttpAcceptor first = httpAcceptorHandlerIterator.next();
        assertEntryPoint("api.gravitee.io", "/", first);
        Assert.assertEquals(1001, first.priority());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveTwoHttpAcceptors_updateReactable() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable updateReactable = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler("api.gravitee.io", "/");
        when(reactorHandlerFactoryManager.create(updateReactable)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.update(updateReactable);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(2, httpAcceptorHandlers.size());
        assertEntryPoint("api.gravitee.io", "/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveMultipleHttpAcceptors_multipleCreateReactable() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        DummyReactable reactable3 = createReactable("reactable3");
        ReactorHandler handler3 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a-v1")
        );
        when(reactorHandlerFactoryManager.create(reactable3)).thenReturn(List.of(handler3));
        reactorHandlerRegistry.create(reactable3);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(17, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("apiX.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveMultipleHttpAcceptors_multipleVhostsWithSubPaths() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a/b/c")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        DummyReactable reactable3 = createReactable("reactable3");
        ReactorHandler handler3 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a/b/a"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a/b/b"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a/b/d"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a/b/e"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a/b/f"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a/b/c1/sub"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a/b/c1/sub"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a/b/c1/sub")
        );

        when(reactorHandlerFactoryManager.create(reactable3)).thenReturn(List.of(handler3));
        reactorHandlerRegistry.create(reactable3);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(17, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/a/b/c1/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("apiX.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a/b/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a/b/f/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a/b/e/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a/b/d/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a/b/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a/b/c1/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a/b/c1/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveMultipleHttpAcceptors_multipleVhostsWithSubPathsAndWildcards() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler(
            new OverlappingHttpAcceptor(null, "/"),
            new OverlappingHttpAcceptor("*.gravitee.io", "/"),
            new OverlappingHttpAcceptor("test.gravitee.io", "/")
        );
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("test.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("test.gravitee.io", "/a/b"),
            new OverlappingHttpAcceptor("test.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("1.test.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("2.test.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("3.test.gravitee.io", "/a/b/c")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        DummyReactable reactable3 = createReactable("reactable3");
        ReactorHandler handler3 = createReactorHandler(
            new OverlappingHttpAcceptor("*.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("*.gravitee.io", "/a/b/c/sub"),
            new OverlappingHttpAcceptor("*.foo.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("*.foo.gravitee.io", "/a/b/c/sub"),
            new OverlappingHttpAcceptor("*.test.gravitee.io", "/a/b/c"),
            new OverlappingHttpAcceptor("*.test.gravitee.io", "/a/b/c/sub")
        );
        when(reactorHandlerFactoryManager.create(reactable3)).thenReturn(List.of(handler3));
        reactorHandlerRegistry.create(reactable3);

        DummyReactable reactable4 = createReactable("reactable4");
        ReactorHandler handler4 = createReactorHandler(
            new OverlappingHttpAcceptor(null, "/a/b/a"),
            new OverlappingHttpAcceptor(null, "/a/b/b"),
            new OverlappingHttpAcceptor(null, "/a/b/c"),
            new OverlappingHttpAcceptor(null, "/a/b/a/sub"),
            new OverlappingHttpAcceptor(null, "/a/b/b/sub"),
            new OverlappingHttpAcceptor(null, "/a/b/c/sub")
        );

        when(reactorHandlerFactoryManager.create(reactable4)).thenReturn(List.of(handler4));
        reactorHandlerRegistry.create(reactable4);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(21, httpAcceptorHandlers.size());
        assertEntryPoint("3.test.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("2.test.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("1.test.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".test.gravitee.io", "/a/b/c/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".test.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("test.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("test.gravitee.io", "/a/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("test.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("test.gravitee.io", "/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".foo.gravitee.io", "/a/b/c/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".foo.gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".gravitee.io", "/a/b/c/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".gravitee.io", "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(".gravitee.io", "/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/c/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/c/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/b/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/a/sub/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/a/b/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveMultipleHttpAcceptors_multipleUpdateReactable() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        DummyReactable reactable3 = createReactable("reactable3");
        ReactorHandler handler3 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a-v1"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a-v1")
        );
        when(reactorHandlerFactoryManager.create(reactable3)).thenReturn(List.of(handler3));
        reactorHandlerRegistry.create(reactable3);

        reactable2 = createReactable("reactable2");
        handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/b")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.update(reactable2);

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(17, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("apiX.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a-v1/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveOneEntrypoint_updateSameReactableWithVHost() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Assert.assertEquals(1, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());

        for (int i = 0; i < 100; i++) {
            final DummyReactable toUpdate = createReactable("reactable1");
            final ReactorHandler handlerUpdate = createReactorHandler("api.gravitee.io", "/new-path");
            when(reactorHandlerFactoryManager.create(toUpdate)).thenReturn(List.of(handlerUpdate));
            reactorHandlerRegistry.update(toUpdate);
            Assert.assertEquals(
                "Size of acceptors list should be 1 (i=" + i + ")",
                1,
                reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size()
            );
        }

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(1, httpAcceptorHandlers.size());
        assertEntryPoint("api.gravitee.io", "/new-path/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHaveOneEntrypoint_updateSameReactableWithContextPath() throws InterruptedException {
        DummyReactable reactable = createReactable("reactable");
        ReactorHandler handler = createReactorHandler("/c");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Assert.assertEquals(1, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());

        for (int i = 0; i < 100; i++) {
            final Reactable toUpdate = createReactable("reactable");
            final ReactorHandler handlerUpdate = createReactorHandler("/c");
            when(reactorHandlerFactoryManager.create(toUpdate)).thenReturn(List.of(handlerUpdate));
            reactorHandlerRegistry.update(toUpdate);
            Assert.assertEquals(
                "Size of acceptors list should be 1 (i=" + i + ")",
                1,
                reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size()
            );
        }

        final Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(1, httpAcceptorHandlers.size());
        assertEntryPoint(null, "/c/", httpAcceptorHandlerIterator.next());
    }

    @Test
    public void shouldHave100HttpAcceptors_createThenUpdateMultiThreads() throws InterruptedException {
        ExecutorService executorService = null;

        try {
            executorService = Executors.newFixedThreadPool(10);
            List<Runnable> runnables = new ArrayList<>();

            for (int i = 0; i < 100; i++) {
                final DummyReactable toCreate = createReactable("reactable" + i);
                final ReactorHandler handler = createReactorHandler("api.gravitee.io", "/new-path" + i);
                when(reactorHandlerFactoryManager.create(toCreate)).thenReturn(List.of(handler));
                runnables.add(() -> reactorHandlerRegistry.create(toCreate));
            }

            for (Runnable r : runnables) {
                executorService.submit(r);
            }

            // Wait for all creations before going further.
            executorService.shutdown();
            assertTrue(executorService.awaitTermination(10000, TimeUnit.MILLISECONDS));

            Assert.assertEquals(100, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());

            executorService = Executors.newFixedThreadPool(10);
            runnables = new ArrayList<>();

            for (int i = 0; i < 100; i++) {
                final DummyReactable toUpdate = createReactable("reactable" + i);
                final ReactorHandler handler = createReactorHandler("api.gravitee.io", "/new-path" + i);
                when(reactorHandlerFactoryManager.create(toUpdate)).thenReturn(List.of(handler));
                runnables.add(() -> reactorHandlerRegistry.update(toUpdate));
            }

            for (Runnable r : runnables) {
                executorService.submit(r);
            }

            executorService.shutdown();
            assertTrue(executorService.awaitTermination(10000, TimeUnit.MILLISECONDS));

            Assert.assertEquals(100, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
        } finally {
            if (executorService != null) {
                executorService.shutdownNow();
            }
        }
    }

    @Test
    public void shouldHaveNoEntrypoint_removeSameReactable() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable updateReactable = createReactable("reactable1");
        reactorHandlerRegistry.remove(updateReactable);

        Assert.assertEquals(0, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
    }

    @Test
    public void shouldHaveNoEntrypoint_removeUnknownEntrypoint() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.remove(reactable);

        Assert.assertEquals(0, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
    }

    @Test
    public void shouldHaveMultipleHttpAcceptors_multipleRemoveReactable() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable reactable2 = createReactable("reactable2");
        ReactorHandler handler2 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/a"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/a")
        );
        when(reactorHandlerFactoryManager.create(reactable2)).thenReturn(List.of(handler2));
        reactorHandlerRegistry.create(reactable2);

        DummyReactable reactable3 = createReactable("reactable3");
        ReactorHandler handler3 = createReactorHandler(
            new OverlappingHttpAcceptor("api.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api1.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api2.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api3.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api4.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("apiX.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api10.gravitee.io", "/b"),
            new OverlappingHttpAcceptor("api11.gravitee.io", "/b")
        );
        when(reactorHandlerFactoryManager.create(reactable3)).thenReturn(List.of(handler3));
        reactorHandlerRegistry.create(reactable3);

        Collection<HttpAcceptor> httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        Iterator<HttpAcceptor> httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(17, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("apiX.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint(null, "/", httpAcceptorHandlerIterator.next());

        reactorHandlerRegistry.remove(reactable);
        httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(16, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("apiX.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/a/", httpAcceptorHandlerIterator.next());

        reactorHandlerRegistry.remove(reactable2);
        httpAcceptorHandlers = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        httpAcceptorHandlerIterator = httpAcceptorHandlers.iterator();
        Assert.assertEquals(8, httpAcceptorHandlers.size());
        assertEntryPoint("apiX.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api4.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api3.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api2.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api1.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api11.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());
        assertEntryPoint("api10.gravitee.io", "/b/", httpAcceptorHandlerIterator.next());

        reactorHandlerRegistry.remove(reactable3);
        Assert.assertEquals(0, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
    }

    @Test
    public void shouldHaveOneHttpAcceptorAndOneDummyAcceptor_singleReactable() {
        Reactable reactable = createReactable("reactable1");

        ReactorHandler handler = createReactorHandler(new DefaultHttpAcceptor("/products/v1"), new DefaultDummyAcceptor("api1"));
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));

        reactorHandlerRegistry.create(reactable);

        final Collection<HttpAcceptor> httpAcceptors = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        final Iterator<HttpAcceptor> httpAcceptorsIterator = httpAcceptors.iterator();
        Assert.assertEquals(1, httpAcceptors.size());
        assertEntryPoint(null, "/products/v1/", httpAcceptorsIterator.next());
        final Collection<DummyAcceptor> dummyAcceptors = reactorHandlerRegistry.getAcceptors(DummyAcceptor.class);
        final Iterator<DummyAcceptor> dummyAcceptorsIterator = dummyAcceptors.iterator();
        Assert.assertEquals(1, httpAcceptors.size());
        Assert.assertEquals("api1", dummyAcceptorsIterator.next().apiId());
    }

    @Test
    public void shouldHaveNoEntrypoints_removeSameReactableWithHttpAndDummyAcceptors() {
        DummyReactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler(new DefaultHttpAcceptor("/products/v1"), new DefaultDummyAcceptor("api1"));
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        DummyReactable updateReactable = createReactable("reactable1");
        reactorHandlerRegistry.remove(updateReactable);

        Assert.assertEquals(0, reactorHandlerRegistry.getAcceptors(HttpAcceptor.class).size());
        Assert.assertEquals(0, reactorHandlerRegistry.getAcceptors(DummyAcceptor.class).size());
    }

    @Test
    public void shouldReturnUnmodifiableListFromGetAcceptors() {
        Reactable reactable = createReactable("reactable1");
        ReactorHandler handler = createReactorHandler("/");
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);

        Collection<HttpAcceptor> acceptorList = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
        Assert.assertEquals(1, acceptorList.size());

        try {
            ((List<HttpAcceptor>) acceptorList).add(mock(HttpAcceptor.class));
            Assert.fail("Expected UnsupportedOperationException");
        } catch (UnsupportedOperationException e) {
            // expected: list is unmodifiable
        }
    }

    @Test
    public void should_not_lose_acceptors_when_registering_concurrently_for_same_reactable() throws InterruptedException {
        int threadCount = 8;
        int iterations = 200;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        try {
            for (int i = 0; i < iterations; i++) {
                String id = "concurrent" + i;
                DummyReactable reactable = createReactable(id);
                // Each create() call produces its own handler with a distinct acceptor
                when(reactorHandlerFactoryManager.create(reactable)).thenAnswer(invocation ->
                    List.of(createReactorHandler(new DefaultDummyAcceptor(id)))
                );

                var start = new java.util.concurrent.CountDownLatch(1);
                var done = new java.util.concurrent.CountDownLatch(threadCount);
                for (int t = 0; t < threadCount; t++) {
                    pool.submit(() -> {
                        try {
                            start.await();
                            reactorHandlerRegistry.create(reactable);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertTrue("create() calls did not finish in time", done.await(30, TimeUnit.SECONDS));

                // A ReactableAcceptors entry lost by a concurrent register() leaves its acceptors
                // registered forever: remove() cannot see them anymore.
                reactorHandlerRegistry.remove(reactable);
                Assert.assertEquals(
                    "Acceptors leaked by concurrent register() calls",
                    0,
                    reactorHandlerRegistry.getAcceptors(DummyAcceptor.class).size()
                );
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void shouldNotThrowConcurrentModificationException_concurrentReadersAndWriters() throws InterruptedException {
        // Pre-populate some APIs so readers always have something to iterate
        for (int i = 0; i < 5; i++) {
            DummyReactable reactable = createReactable("seed" + i);
            ReactorHandler handler = createReactorHandler("/seed" + i);
            when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
            reactorHandlerRegistry.create(reactable);
        }

        var errors = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var writerDone = new java.util.concurrent.atomic.AtomicBoolean(false);

        // Pre-build and stub a bounded pool of reactables: stubbing the shared mock inside the writer
        // loop accumulates thousands of stubbings, making each iteration slower and slower until the
        // writer no longer finishes in time on slow CI executors.
        int poolSize = 50;
        List<DummyReactable> pool = new ArrayList<>();
        for (int i = 0; i < poolSize; i++) {
            String id = "stress" + i;
            DummyReactable reactable = createReactable(id);
            ReactorHandler handler = createReactorHandler(new DefaultHttpAcceptor("/" + id), new DefaultDummyAcceptor(id));
            when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
            pool.add(reactable);
        }

        // Reader threads: continuously iterate getAcceptors on event-loop-like threads
        int readerCount = 4;
        ExecutorService readers = Executors.newFixedThreadPool(readerCount);
        for (int r = 0; r < readerCount; r++) {
            readers.submit(() -> {
                while (!writerDone.get() && errors.get() == null) {
                    try {
                        Collection<HttpAcceptor> snapshot = reactorHandlerRegistry.getAcceptors(HttpAcceptor.class);
                        for (HttpAcceptor a : snapshot) {
                            // force full iteration
                            a.path();
                        }
                        // Also iterate DummyAcceptor (simulates TcpAcceptor, separate map key)
                        Collection<DummyAcceptor> dummySnapshot = reactorHandlerRegistry.getAcceptors(DummyAcceptor.class);
                        for (DummyAcceptor d : dummySnapshot) {
                            d.apiId();
                        }
                    } catch (Throwable t) {
                        errors.compareAndSet(null, t);
                    }
                }
            });
        }

        // Writer thread: create and remove reactables a fixed number of times so the amount of work
        // does not depend on the executor speed
        ExecutorService writer = Executors.newSingleThreadExecutor();
        writer.submit(() -> {
            try {
                for (int i = 0; i < 2000 && errors.get() == null; i++) {
                    DummyReactable reactable = pool.get(i % poolSize);
                    reactorHandlerRegistry.create(reactable);
                    reactorHandlerRegistry.remove(reactable);
                }
            } catch (Throwable t) {
                errors.compareAndSet(null, t);
            } finally {
                writerDone.set(true);
            }
        });

        readers.shutdown();
        writer.shutdown();
        assertTrue("Writer did not finish", writer.awaitTermination(30, TimeUnit.SECONDS));
        assertTrue("Readers did not finish", readers.awaitTermination(30, TimeUnit.SECONDS));

        Assert.assertNull("Concurrent modification detected: " + errors.get(), errors.get());
    }

    @Test
    public void hostIndex_shouldForgetAnUndeployedApi() {
        Reactable cover = createReactable("cover");
        deploy(cover, createReactorHandler("gw.example.com", "/"));

        reactorHandlerRegistry.remove(cover);

        assertThat(indexed("withHost")).isEmpty();
        assertThat(indexed("withoutHost")).isEmpty();
    }

    @Test
    public void hostIndex_shouldBeEmptiedByClear() {
        deploy(createReactable("cover"), createReactorHandler("gw.example.com", "/"));
        deploy(createReactable("echo"), createReactorHandler("/echo"));

        reactorHandlerRegistry.clear();

        assertThat(indexed("withHost")).isEmpty();
        assertThat(indexed("withoutHost")).isEmpty();
    }

    @Test
    public void hostIndex_shouldFollowARedeploymentThatAddsAHost() {
        Reactable api = createReactable("api");
        deploy(api, createReactorHandler("/api"));

        ReactorHandler redeployed = createReactorHandler("gw.example.com", "/");
        when(reactorHandlerFactoryManager.create(api)).thenReturn(List.of(redeployed));
        reactorHandlerRegistry.update(api);

        assertThat(indexed("withHost")).containsExactly(api);
        assertThat(indexed("withoutHost")).isEmpty();
    }

    @Test
    public void hostIndex_shouldFollowARedeploymentThatRemovesTheHost() {
        Reactable api = createReactable("api");
        deploy(api, createReactorHandler("gw.example.com", "/"));

        ReactorHandler redeployed = createReactorHandler("/api");
        when(reactorHandlerFactoryManager.create(api)).thenReturn(List.of(redeployed));
        reactorHandlerRegistry.update(api);

        assertThat(indexed("withHost")).isEmpty();
        assertThat(indexed("withoutHost")).containsExactly(api);
    }

    @Test
    public void hostIndex_shouldHoldAnApiWithBothKindsInBothSets() {
        Reactable mixed = createReactable("mixed");
        deploy(mixed, createReactorHandler(new DefaultHttpAcceptor("gw.example.com", "/"), new DefaultHttpAcceptor("/mixed")));

        assertThat(indexed("withHost")).containsExactly(mixed);
        assertThat(indexed("withoutHost")).containsExactly(mixed);
    }

    @Test
    public void hostCoverage_shouldNotReadTheAcceptorsOfAnotherHostlessApi() {
        AtomicInteger reads = new AtomicInteger();
        deploy(createReactable("first"), countingHandler(new DefaultHttpAcceptor("/first"), reads));
        reads.set(0);

        deploy(createReactable("second"), createReactorHandler("/second"));

        assertThat(reads).hasValue(0);
    }

    @Test
    public void hostCoverage_shouldNotReadTheAcceptorsOfAnotherHostScopedApi() {
        AtomicInteger reads = new AtomicInteger();
        deploy(createReactable("first"), countingHandler(new DefaultHttpAcceptor("a.example.com", "/first"), reads));
        reads.set(0);

        deploy(createReactable("second"), createReactorHandler("b.example.com", "/second"));

        assertThat(reads).hasValue(0);
    }

    private void deploy(Reactable reactable, ReactorHandler handler) {
        when(reactorHandlerFactoryManager.create(reactable)).thenReturn(List.of(handler));
        reactorHandlerRegistry.create(reactable);
    }

    /** The overlap scan skips reactables gone from the registry, so only the sets themselves show a missed clean-up. */
    private List<Object> indexed(String field) {
        return new ArrayList<>((Collection<?>) assertThat(reactorHandlerRegistry).extracting(field).actual());
    }

    /** The overlap scan walks the stored acceptor list of each API it compares with; this counts those walks. */
    private ReactorHandler countingHandler(Acceptor<?> acceptor, AtomicInteger reads) {
        List<Acceptor<?>> acceptors = new AbstractList<>() {
            @Override
            public Acceptor<?> get(int index) {
                return acceptor;
            }

            @Override
            public int size() {
                return 1;
            }

            @Override
            public Iterator<Acceptor<?>> iterator() {
                reads.incrementAndGet();
                return super.iterator();
            }
        };
        ReactorHandler handler = mock(ReactorHandler.class);
        when(handler.acceptors()).thenReturn(acceptors);
        return handler;
    }

    private void assertEntryPoint(String host, String path, HttpAcceptor httpAcceptor) {
        Assert.assertEquals(host, httpAcceptor.host());
        Assert.assertEquals(path, httpAcceptor.path());
    }

    private DummyReactable createReactable(String id) {
        return new DummyReactable(id);
    }

    private ReactorHandler createReactorHandler(String contextPath) {
        return createReactorHandler(new DefaultHttpAcceptor(contextPath));
    }

    private ReactorHandler createReactorHandler(String virtualHost, String contextPath) {
        return createReactorHandler(new DefaultHttpAcceptor(virtualHost, contextPath));
    }

    private ReactorHandler createReactorHandler(Acceptor<?>... httpAcceptors) {
        ReactorHandler handler = mock(ReactorHandler.class);

        List<Acceptor<?>> acceptors = Arrays.stream(httpAcceptors)
            .peek(acceptor -> {
                if (acceptor instanceof DefaultHttpAcceptor) {
                    ((DefaultHttpAcceptor) acceptor).reactor(handler);
                } else if (acceptor instanceof DefaultDummyAcceptor) {
                    ((DefaultDummyAcceptor) acceptor).reactor(handler);
                }
            })
            .collect(Collectors.toList());

        when(handler.acceptors()).thenReturn(acceptors);

        return handler;
    }

    private static class DefaultDummyAcceptor implements DummyAcceptor {

        private final String apiId;
        private ReactorHandler reactor;

        public DefaultDummyAcceptor(final ReactorHandler reactor, final String apiId) {
            this.reactor = reactor;
            this.apiId = apiId;
        }

        public DefaultDummyAcceptor(final String apiId) {
            this(null, apiId);
        }

        public void reactor(ReactorHandler reactor) {
            this.reactor = reactor;
        }

        @Override
        public String apiId() {
            return apiId;
        }

        @Override
        public ReactorHandler reactor() {
            return reactor;
        }

        @Override
        public int compareTo(@Nonnull DummyAcceptor o) {
            return 0;
        }
    }

    private interface DummyAcceptor extends Acceptor<DummyAcceptor> {
        String apiId();
    }

    private static class DummyReactable implements Reactable {

        private final String id;

        public DummyReactable(String id) {
            this.id = id;
        }

        @Override
        public int hashCode() {
            return id.hashCode();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            DummyReactable that = (DummyReactable) o;
            return id.equals(that.id);
        }

        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public <D> Set<D> dependencies(Class<D> type) {
            return null;
        }
    }
}
