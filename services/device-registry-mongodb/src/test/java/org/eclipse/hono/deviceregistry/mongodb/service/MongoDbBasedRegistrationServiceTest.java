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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.HttpURLConnection;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.eclipse.hono.client.telemetry.EventSender;
import org.eclipse.hono.client.util.MessagingClientProvider;
import org.eclipse.hono.config.ServiceConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.config.AbstractMongoDbBasedRegistryConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.config.MongoDbBasedRegistrationConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedCredentialsDao;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedDeviceDao;
import org.eclipse.hono.deviceregistry.service.device.AutoProvisionerConfigProperties;
import org.eclipse.hono.deviceregistry.service.device.EdgeDeviceAutoProvisioner;
import org.eclipse.hono.deviceregistry.service.tenant.TenantInformationService;
import org.eclipse.hono.deviceregistry.service.tenant.TenantKey;
import org.eclipse.hono.deviceregistry.util.Assertions;
import org.eclipse.hono.service.management.OperationResult;
import org.eclipse.hono.service.management.device.Device;
import org.eclipse.hono.service.management.device.DeviceManagementService;
import org.eclipse.hono.service.management.tenant.RegistrationLimits;
import org.eclipse.hono.service.management.tenant.Tenant;
import org.eclipse.hono.service.registration.AbstractRegistrationServiceTest;
import org.eclipse.hono.service.registration.RegistrationService;
import org.eclipse.hono.util.MessagingType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.opentracing.Span;
import io.opentracing.noop.NoopSpan;
import io.opentracing.noop.NoopTracerFactory;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.junit5.Timeout;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;

/**
 * Tests verifying behavior of {@link MongoDbBasedRegistrationService} and
 * {@link MongoDbBasedDeviceManagementService}.
 */
@ExtendWith(VertxExtension.class)
@ExtendWith(MockitoExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 5, timeUnit = TimeUnit.SECONDS)
@Execution(ExecutionMode.SAME_THREAD)
public class MongoDbBasedRegistrationServiceTest implements AbstractRegistrationServiceTest {

    private static final Logger LOG = LoggerFactory.getLogger(MongoDbBasedRegistrationServiceTest.class);

    private static final MongoDbBasedRegistrationConfigProperties registrationServiceConfig = new MongoDbBasedRegistrationConfigProperties();
    private static final ServiceConfigProperties serviceConfig = new ServiceConfigProperties();

    private static MongoDbBasedDeviceDao deviceDao;
    private static MongoDbBasedCredentialsDao credentialsDao;
    private static MongoDbBasedRegistrationService registrationService;
    private static MongoDbBasedDeviceManagementService deviceManagementService;

    @Mock
    private TenantInformationService tenantInformationService;

    /**
     * Starts up the service.
     *
     * @param testContext The test context to use for running asynchronous tests.
     * @param vertx The Vert.x instance to use for asynchronous operations.
     */
    @BeforeAll
    public void startService(final VertxTestContext testContext, final Vertx vertx) {

        // set the cache max age for registration assertions
        // to non-default value for testing purposes
        registrationServiceConfig
                .setCacheMaxAge(AbstractMongoDbBasedRegistryConfigProperties.DEFAULT_MAX_AGE_SECONDS + 123);
        deviceDao = MongoDbTestUtils.getDeviceDao(vertx);
        credentialsDao = MongoDbTestUtils.getCredentialsDao(vertx);
        deviceManagementService = new MongoDbBasedDeviceManagementService(
                vertx,
                deviceDao,
                credentialsDao,
                registrationServiceConfig,
                serviceConfig);

        final EdgeDeviceAutoProvisioner edgeDeviceAutoProvisioner = new EdgeDeviceAutoProvisioner(
                vertx,
                deviceManagementService,
                mockEventSenders(),
                new AutoProvisionerConfigProperties(),
                NoopTracerFactory.create());

        registrationService = new MongoDbBasedRegistrationService(deviceDao, registrationServiceConfig);
        registrationService.setEdgeDeviceAutoProvisioner(edgeDeviceAutoProvisioner);

        Future.all(deviceDao.createIndices(), credentialsDao.createIndices()).onComplete(testContext.succeedingThenComplete());
    }

    /**
     * Starts up the service.
     *
     * @param testInfo Test case meta information.
     */
    @BeforeEach
    public void setup(final TestInfo testInfo) {

        LOG.info("running {}", testInfo.getDisplayName());
        lenient().when(tenantInformationService.getTenant(anyString(), any())).thenReturn(Future.succeededFuture(new Tenant()));
        lenient().when(tenantInformationService.tenantExists(anyString(), any())).thenAnswer(invocation -> {
            return Future.succeededFuture(OperationResult.ok(
                    HttpURLConnection.HTTP_OK,
                    TenantKey.from(invocation.getArgument(0)),
                    Optional.empty(),
                    Optional.empty()));
        });

        registrationService.setTenantInformationService(tenantInformationService);
        deviceManagementService.setTenantInformationService(tenantInformationService);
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
    public RegistrationService getRegistrationService() {
        return registrationService;
    }

    @Override
    public DeviceManagementService getDeviceManagementService() {
        return deviceManagementService;
    }

    @Override
    public long getConfiguredRegistrationAssertionCacheMaxAge() {
        return registrationServiceConfig.getCacheMaxAge();
    }

    private MessagingClientProvider<EventSender> mockEventSenders() {
        final EventSender eventSender = mock(EventSender.class);
        when(eventSender.getMessagingType()).thenReturn(MessagingType.amqp);
        when(eventSender.start()).thenReturn(Future.succeededFuture());
        when(eventSender.stop()).thenReturn(Future.succeededFuture());

        return new MessagingClientProvider<EventSender>().setClient(eventSender);
    }

    /**
     * Verifies that a request to create more devices than the globally configured limit fails with a 403.
     *
     * @param ctx The vert.x test context.
     */
    @Test
    public void testCreateDeviceFailsIfGlobalDeviceLimitHasBeenReached(final VertxTestContext ctx) {

        registrationServiceConfig.setMaxDevicesPerTenant(1);

        getDeviceManagementService().createDevice(TENANT, Optional.empty(), new Device(), NoopSpan.INSTANCE)
            .onFailure(ctx::failNow)
            .compose(ok -> getDeviceManagementService().createDevice(TENANT, Optional.empty(), new Device(), NoopSpan.INSTANCE))
            .onComplete(ctx.failing(t -> {
                ctx.verify(() -> Assertions.assertServiceInvocationException(t, HttpURLConnection.HTTP_FORBIDDEN));
                ctx.completeNow();
            }));
    }

    /**
     * Verifies that a request to create more devices than the limit configured at the tenant level fails with a 403.
     *
     * @param ctx The vert.x test context.
     */
    @Test
    public void testCreateDeviceFailsIfTenantLevelDeviceLimitHasBeenReached(final VertxTestContext ctx) {

        registrationServiceConfig.setMaxDevicesPerTenant(3);
        when(tenantInformationService.getTenant(anyString(), any())).thenReturn(
                Future.succeededFuture(new Tenant().setRegistrationLimits(new RegistrationLimits().setMaxNumberOfDevices(1))));

        getDeviceManagementService().createDevice(TENANT, Optional.empty(), new Device(), NoopSpan.INSTANCE)
            .onFailure(ctx::failNow)
            .compose(ok -> getDeviceManagementService().createDevice(TENANT, Optional.empty(), new Device(), NoopSpan.INSTANCE))
            .onComplete(ctx.failing(t -> {
                ctx.verify(() -> Assertions.assertServiceInvocationException(t, HttpURLConnection.HTTP_FORBIDDEN));
                ctx.completeNow();
            }));
    }

    /**
     * Verifies that a request to create device with device id which does not match the device id pattern fails with a 400.
     *
     * @param ctx The vert.x test context.
     */
    @Test
    public void testCreateDeviceFailsIfDeviceIdDoesNotMatchDeviceIdPattern(final VertxTestContext ctx) {
        getDeviceManagementService().createDevice(TENANT, Optional.of(INVALID_DEVICE), new Device(), NoopSpan.INSTANCE)
            .onComplete(ctx.failing(t -> {
                ctx.verify(() -> Assertions.assertServiceInvocationException(t, HttpURLConnection.HTTP_BAD_REQUEST));
                ctx.completeNow();
            }));
    }

    /**
     * Verifies that a request to delete a device succeeds even if the tenant that the device belongs to does not
     * exist (anymore).
     *
     * @param ctx The vert.x test context.
     */
    @SuppressWarnings("unchecked")
    @Test
    public void testDeleteDeviceSucceedsForNonExistingTenant(final VertxTestContext ctx) {
        when(tenantInformationService.tenantExists(eq(TENANT), any(Span.class)))
            .thenReturn(
                    // report that tenant exists when createDevice is invoked
                    Future.succeededFuture(OperationResult.ok(
                            HttpURLConnection.HTTP_OK,
                            TenantKey.from(TENANT),
                            Optional.empty(),
                            Optional.empty())),
                    // report that tenant does not exist afterwards
                    Future.succeededFuture(OperationResult.from(HttpURLConnection.HTTP_NOT_FOUND)));

        getDeviceManagementService().createDevice(TENANT, Optional.empty(), new Device(), NoopSpan.INSTANCE)
            .compose(result -> getDeviceManagementService().deleteDevice(
                    TENANT,
                    result.getPayload().getId(),
                    Optional.empty(),
                    NoopSpan.INSTANCE))
            .onComplete(ctx.succeedingThenComplete());
    }
}

