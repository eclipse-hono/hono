/*******************************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information regarding copyright ownership.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.hono.service.http;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static com.google.common.truth.Truth.assertThat;

import org.eclipse.hono.test.VertxMockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.handler.AuthenticationHandler;

/**
 * Tests verifying behavior of {@link HttpServiceBase}.
 */
public class HttpServiceBaseTest {

    private Vertx vertx;
    private HttpServer insecureServer;

    /**
     * Sets up common mock objects used by the test cases.
     */
    @BeforeEach
    public void initMocks() {
        vertx = mock(Vertx.class);
        insecureServer = mock(HttpServer.class);
        when(insecureServer.requestHandler(any())).thenReturn(insecureServer);
        when(insecureServer.listen(VertxMockSupport.anyHandler())).thenAnswer(invocation -> {
            final var handler = invocation.<io.vertx.core.Handler<io.vertx.core.AsyncResult<HttpServer>>> getArgument(
                    0);
            handler.handle(Future.succeededFuture(insecureServer));
            return insecureServer;
        });
        when(vertx.createHttpServer(any())).thenReturn(insecureServer);
    }

    private HttpServiceBase<HttpServiceConfigProperties> createServer(final HttpServiceConfigProperties config) {
        final HttpServiceBase<HttpServiceConfigProperties> server = new HttpServiceBase<>() {
        };
        server.setConfig(config);
        server.init(vertx, mock(Context.class));
        return server;
    }

    /**
     * Verifies that the service fails to start up if authentication is required according to its default configuration
     * but no authentication handler has been set.
     */
    @Test
    public void testStartFailsIfAuthenticationRequiredByDefaultButNoHandlerSet() {

        // GIVEN a server which requires authentication by default but has no auth handler set
        final HttpServiceConfigProperties config = new HttpServiceConfigProperties();
        config.setInsecurePortEnabled(true);
        final HttpServiceBase<HttpServiceConfigProperties> server = createServer(config);

        // WHEN starting the service
        final Future<Void> startupTracker = server.startInternal();

        // THEN startup fails before any HTTP server is created
        assertThat(startupTracker.failed()).isTrue();
        assertThat(startupTracker.cause()).isInstanceOf(IllegalStateException.class);
        verify(vertx, never()).createHttpServer(any());
    }

    /**
     * Verifies that the service starts up successfully if authentication is required according to its configuration and
     * an authentication handler has been set.
     */
    @Test
    public void testStartSucceedsIfAuthenticationRequiredAndHandlerSet() {

        // GIVEN a server which requires authentication and has an auth handler set
        final HttpServiceConfigProperties config = new HttpServiceConfigProperties();
        config.setAuthenticationRequired(true);
        config.setInsecurePortEnabled(true);
        final HttpServiceBase<HttpServiceConfigProperties> server = createServer(config);
        server.setAuthHandler(mock(AuthenticationHandler.class));

        // WHEN starting the service
        final Future<Void> startupTracker = server.startInternal();

        // THEN startup succeeds
        assertThat(startupTracker.succeeded()).isTrue();
    }

    /**
     * Verifies that the service starts up successfully if the authentication handler is set during initialization before
     * the server is started.
     */
    @Test
    public void testStartSucceedsIfHandlerIsSetDuringPreStartServers() {

        // GIVEN a server which requires authentication by default and sets its auth handler during initialization
        final HttpServiceConfigProperties config = new HttpServiceConfigProperties();
        config.setInsecurePortEnabled(true);
        final HttpServiceBase<HttpServiceConfigProperties> server = new HttpServiceBase<>() {

            @Override
            protected Future<Void> preStartServers() {
                setAuthHandler(mock(AuthenticationHandler.class));
                return Future.succeededFuture();
            }
        };
        server.setConfig(config);
        server.init(vertx, mock(Context.class));

        // WHEN starting the service
        final Future<Void> startupTracker = server.startInternal();

        // THEN startup succeeds
        assertThat(startupTracker.succeeded()).isTrue();
    }

    /**
     * Verifies that the service starts up successfully if authentication is not required according to its configuration
     * and no authentication handler has been set.
     */
    @Test
    public void testStartSucceedsIfAuthenticationNotRequired() {

        // GIVEN a server which does not require authentication and has no auth handler set
        final HttpServiceConfigProperties config = new HttpServiceConfigProperties();
        config.setAuthenticationRequired(false);
        config.setInsecurePortEnabled(true);
        final HttpServiceBase<HttpServiceConfigProperties> server = createServer(config);

        // WHEN starting the service
        final Future<Void> startupTracker = server.startInternal();

        // THEN startup succeeds
        assertThat(startupTracker.succeeded()).isTrue();
    }
}
