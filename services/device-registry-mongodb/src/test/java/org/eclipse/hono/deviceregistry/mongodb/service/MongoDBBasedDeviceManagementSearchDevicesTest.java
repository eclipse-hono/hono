/*****************************************************************************
 * Copyright (c) 2020 Contributors to the Eclipse Foundation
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
package org.eclipse.hono.deviceregistry.mongodb.service;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.eclipse.hono.config.ServiceConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.config.MongoDbBasedRegistrationConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedCredentialsDao;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedDeviceDao;
import org.eclipse.hono.service.management.device.AbstractDeviceManagementSearchDevicesTest;
import org.eclipse.hono.service.management.device.DeviceManagementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.junit5.Timeout;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;

/**
 * Tests verifying behavior of
 * {@link MongoDbBasedDeviceManagementService#searchDevices(String, int, int, List, List, java.util.Optional, io.opentracing.Span)}.
 */
@ExtendWith(VertxExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 10, timeUnit = TimeUnit.SECONDS)
@Execution(ExecutionMode.SAME_THREAD)
public final class MongoDBBasedDeviceManagementSearchDevicesTest implements AbstractDeviceManagementSearchDevicesTest {

    private static final Logger LOG = LoggerFactory.getLogger(MongoDBBasedDeviceManagementSearchDevicesTest.class);

    private static final MongoDbBasedRegistrationConfigProperties config = new MongoDbBasedRegistrationConfigProperties();
    private static final ServiceConfigProperties serviceConfig = new ServiceConfigProperties();

    private static MongoDbBasedDeviceDao deviceDao;
    private static MongoDbBasedCredentialsDao credentialsDao;
    private static MongoDbBasedDeviceManagementService service;

    /**
     * Starts up the service.
     *
     * @param testContext The test context to use for running asynchronous tests.
     * @param vertx The Vert.x instance to use for asynchronous operations.
     */
    @BeforeAll
    public void setup(final VertxTestContext testContext, final Vertx vertx) {

        deviceDao = MongoDbTestUtils.getDeviceDao(vertx);
        credentialsDao = MongoDbTestUtils.getCredentialsDao(vertx);
        service = new MongoDbBasedDeviceManagementService(
                vertx,
                deviceDao,
                credentialsDao,
                config,
                serviceConfig);
        Future.all(deviceDao.createIndices(), credentialsDao.createIndices())
            .onComplete(testContext.succeedingThenComplete());
    }

    /**
     * Prints the test name.
     *
     * @param testInfo Test case meta information.
     */
    @BeforeEach
    public void setup(final TestInfo testInfo) {
        LOG.info("running {}", testInfo.getDisplayName());
    }

    /**
     * Cleans up the collection after tests.
     *
     * @param testContext The test context to use for running asynchronous tests.
     */
    @AfterEach
    public void cleanCollection(final VertxTestContext testContext) {
        Future.all(deviceDao.deleteAllFromCollection(), credentialsDao.deleteAllFromCollection())
            .onComplete(testContext.succeedingThenComplete());
    }

    @Override
    public DeviceManagementService getDeviceManagementService() {
        return service;
    }
}
