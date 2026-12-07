/**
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
 */

package org.eclipse.hono.adapter.coap.impl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;

import static com.google.common.truth.Truth.assertThat;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.californium.core.coap.CoAP.Type;
import org.eclipse.californium.core.coap.Request;
import org.eclipse.californium.core.coap.Response;
import org.eclipse.californium.core.network.Endpoint;
import org.eclipse.californium.core.network.Exchange;
import org.eclipse.californium.core.network.serialization.UdpDataSerializer;
import org.eclipse.californium.core.server.MessageDeliverer;
import org.eclipse.hono.adapter.coap.CoapAdapterProperties;
import org.eclipse.hono.adapter.coap.option.TimeOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.vertx.core.Vertx;

/**
 * Tests verifying that the endpoints created by {@link ConfigBasedCoapEndpointFactory} understand the time option.
 */
class TimeOptionRegistrationTest {

    /**
     * Verifies that more than one factory can be created, e.g. one per adapter verticle instance.
     */
    @Test
    void testFactoryCanBeCreatedMoreThanOnce() {
        final Vertx vertx = mock(Vertx.class);
        final CoapAdapterProperties properties = new CoapAdapterProperties();

        assertDoesNotThrow(() -> new ConfigBasedCoapEndpointFactory(vertx, properties));
        assertDoesNotThrow(() -> new ConfigBasedCoapEndpointFactory(vertx, properties));
    }

    /**
     * Verifies that the insecure endpoint parses the time option of an incoming request.
     * <p>
     * If the time option isn't in the endpoint's option registry, Californium's parser either
     * drops the option or parses it as an option of unknown format.
     *
     * @throws Exception if the endpoint cannot be created or started, or the request cannot be sent.
     */
    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void testInsecureEndpointParsesTimeOption() throws Exception {
        final CoapAdapterProperties properties = new CoapAdapterProperties();
        properties.setAuthenticationRequired(false);
        properties.setInsecurePort(0);
        final ConfigBasedCoapEndpointFactory factory = new ConfigBasedCoapEndpointFactory(
                mock(Vertx.class),
                properties);
        final Endpoint endpoint = factory.getInsecureEndpoint()
                .toCompletionStage()
                .toCompletableFuture()
                .get();
        final CompletableFuture<Request> receivedRequest = new CompletableFuture<>();
        endpoint.setMessageDeliverer(new MessageDeliverer() {

            @Override
            public void deliverRequest(final Exchange exchange) {
                receivedRequest.complete(exchange.getRequest());
            }

            @Override
            public void deliverResponse(final Exchange exchange, final Response response) {
                // not used
            }
        });
        endpoint.start();

        try (DatagramSocket socket = new DatagramSocket()) {
            final Request request = Request.newPost();
            request.setType(Type.NON);
            request.setMID(1);
            request.setToken(new byte[] { 1 });
            request.getOptions().addOption(new TimeOption(42));
            final byte[] datagram = new UdpDataSerializer().getByteArray(request);
            socket.send(new DatagramPacket(datagram, datagram.length, endpoint.getAddress()));

            final var timeOption = receivedRequest.get().getOptions().getOtherOption(TimeOption.DEFINITION);
            assertThat(timeOption).isNotNull();
            assertThat(timeOption.getLongValue()).isEqualTo(42L);
        } finally {
            endpoint.destroy();
        }
    }
}
