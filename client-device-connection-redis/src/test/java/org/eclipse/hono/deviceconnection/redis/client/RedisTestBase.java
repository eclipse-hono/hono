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

package org.eclipse.hono.deviceconnection.redis.client;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.testcontainers.containers.GenericContainer;

import io.vertx.redis.client.Redis;
import io.vertx.redis.client.RedisAPI;

/**
 * A base class for tests that require a Redis server.
 */
class RedisTestBase {

    protected static final String REDIS_IMAGE_NAME = System.getProperty("redisImageName", "redis:8-alpine");
    protected static GenericContainer<?> REDIS;
    protected static final int REDIS_PORT = 6379;

    protected Redis redisClient;
    protected RedisAPI api;
    protected RedisCache cache;

    @AfterAll
    static void tearDownAll() {
        if (REDIS != null) {
            REDIS.stop();
            REDIS.close();
        }
    }

    @AfterEach
    void tearDown() {
        if (redisClient != null) {
            redisClient.close();
        }
    }

    protected static String randomKey(final String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}
