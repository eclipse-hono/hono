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
import static org.mockito.Mockito.when;

import static com.google.common.truth.Truth.assertThat;

import java.net.HttpURLConnection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.bson.Document;
import org.eclipse.hono.config.ServiceConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.config.MongoDbBasedCredentialsConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.config.MongoDbBasedRegistrationConfigProperties;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedCredentialsDao;
import org.eclipse.hono.deviceregistry.mongodb.model.MongoDbBasedDeviceDao;
import org.eclipse.hono.deviceregistry.mongodb.utils.MongoDbDocumentBuilder;
import org.eclipse.hono.deviceregistry.service.tenant.TenantInformationService;
import org.eclipse.hono.deviceregistry.service.tenant.TenantKey;
import org.eclipse.hono.deviceregistry.util.Assertions;
import org.eclipse.hono.deviceregistry.util.DeviceRegistryUtils;
import org.eclipse.hono.service.auth.SpringBasedHonoPasswordEncoder;
import org.eclipse.hono.service.credentials.CredentialsService;
import org.eclipse.hono.service.credentials.CredentialsServiceTestBase;
import org.eclipse.hono.service.management.OperationResult;
import org.eclipse.hono.service.management.credentials.Credentials;
import org.eclipse.hono.service.management.credentials.CredentialsDto;
import org.eclipse.hono.service.management.credentials.CredentialsManagementService;
import org.eclipse.hono.service.management.device.DeviceManagementService;
import org.eclipse.hono.service.management.tenant.RegistrationLimits;
import org.eclipse.hono.service.management.tenant.Tenant;
import org.eclipse.hono.util.CacheDirective;
import org.eclipse.hono.util.CredentialsConstants;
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

import com.mongodb.ReadPreference;

import io.opentracing.noop.NoopSpan;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.core.json.pointer.JsonPointer;
import io.vertx.junit5.Timeout;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;

/**
 * Tests for {@link MongoDbBasedCredentialsService}.
 */
@ExtendWith(VertxExtension.class)
@ExtendWith(MockitoExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 10, timeUnit = TimeUnit.SECONDS)
@Execution(ExecutionMode.SAME_THREAD)
public class MongoDbBasedCredentialServiceTest implements CredentialsServiceTestBase {

    private static final Logger LOG = LoggerFactory.getLogger(MongoDbBasedCredentialServiceTest.class);

    private static final MongoDbBasedCredentialsConfigProperties credentialsServiceConfig = new MongoDbBasedCredentialsConfigProperties();
    private static final MongoDbBasedRegistrationConfigProperties registrationServiceConfig = new MongoDbBasedRegistrationConfigProperties();
    private static final ServiceConfigProperties serviceConfig = new ServiceConfigProperties();

    private static MongoDbBasedCredentialsDao credentialsDao;
    private static MongoDbBasedDeviceDao deviceDao;
    private static MongoDbBasedCredentialsService credentialsService;
    private static MongoDbBasedCredentialsManagementService credentialsManagementService;
    private static MongoDbBasedDeviceManagementService deviceManagementService;

    @Mock
    private TenantInformationService tenantInformationService;

    /**
     * Creates the services under test.
     *
     * @param ctx The test context to use for running asynchronous tests.
     * @param vertx The Vert.x instance to use for asynchronous operations.
     */
    @BeforeAll
    public void createServices(final VertxTestContext ctx, final Vertx vertx) {
        // set cache max age to non-default value for the credentials service configuration
        credentialsServiceConfig.setCacheMaxAge(MongoDbBasedCredentialsConfigProperties.DEFAULT_MAX_AGE_SECONDS + 123);

        credentialsDao = MongoDbTestUtils.getCredentialsDao(vertx);
        credentialsService = new MongoDbBasedCredentialsService(credentialsDao, credentialsServiceConfig);
        credentialsManagementService = new MongoDbBasedCredentialsManagementService(
                vertx,
                credentialsDao,
                credentialsServiceConfig,
                new SpringBasedHonoPasswordEncoder());

        deviceDao = MongoDbTestUtils.getDeviceDao(vertx);
        deviceManagementService = new MongoDbBasedDeviceManagementService(
                vertx,
                deviceDao,
                credentialsDao,
                registrationServiceConfig,
                serviceConfig);

        Future.all(deviceDao.createIndices(), credentialsDao.createIndices())
            .onComplete(ctx.succeedingThenComplete());
    }

    /**
     * Starts up the service.
     *
     * @param testInfo Test case meta information.
     */
    @BeforeEach
    public void setup(final TestInfo testInfo) {
        LOG.info("running {}", testInfo.getDisplayName());

        lenient().when(tenantInformationService.getTenant(anyString(), any()))
                        .thenReturn(Future.succeededFuture(new Tenant()));
        lenient().when(tenantInformationService.tenantExists(anyString(), any())).thenAnswer(invocation -> {
                return Future.succeededFuture(OperationResult.ok(
                    HttpURLConnection.HTTP_OK,
                    TenantKey.from(invocation.getArgument(0)),
                    Optional.empty(),
                    Optional.empty()));
        });

        credentialsService.setTenantInformationService(tenantInformationService);
        credentialsManagementService.setTenantInformationService(tenantInformationService);
        deviceManagementService.setTenantInformationService(tenantInformationService);
    }

    /**
     * Cleans up the collection after tests.
     *
     * @param testContext The test context to use for running asynchronous tests.
     */
    @AfterEach
    public void cleanCollection(final VertxTestContext testContext) {
        Future.all(credentialsDao.deleteAllFromCollection(), deviceDao.deleteAllFromCollection())
            .onComplete(testContext.succeedingThenComplete());
    }

    @Override
    public CredentialsService getCredentialsService() {
        return credentialsService;
    }

    @Override
    public CredentialsManagementService getCredentialsManagementService() {
        return credentialsManagementService;
    }

    @Override
    public DeviceManagementService getDeviceManagementService() {
        return deviceManagementService;
    }

    @Override
    public CacheDirective getExpectedCacheDirective(final String credentialsType) {
        switch (credentialsType) {
        case CredentialsConstants.SECRETS_TYPE_HASHED_PASSWORD:
        case CredentialsConstants.SECRETS_TYPE_X509_CERT:
            return DeviceRegistryUtils.getCacheDirective(credentialsServiceConfig.getCacheMaxAge());
        default:
            return CacheDirective.noCacheDirective();
        }
    }

    /**
     * Verifies that a request to update credentials of a device fails with a 403 status code
     * if the number of credentials exceeds the tenant's configured limit.
     *
     * @param ctx The vert.x test context.
     */
    @Test
    public void testUpdateCredentialsFailsForExceededCredentialsPerDeviceLimit(final VertxTestContext ctx) {
        final var tenantId = UUID.randomUUID().toString();
        final var deviceId = UUID.randomUUID().toString();

        when(tenantInformationService.getTenant(eq(tenantId), any()))
            .thenReturn(Future.succeededFuture(new Tenant().setRegistrationLimits(
                    new RegistrationLimits().setMaxCredentialsPerDevice(1))));

        credentialsManagementService.updateCredentials(
                tenantId,
                deviceId,
                List.of(
                        Credentials.createPasswordCredential("device1", "secret"),
                        Credentials.createPasswordCredential("device2", "secret")),
                Optional.empty(),
                NoopSpan.INSTANCE)
            .onComplete(ctx.failing(t -> {
                ctx.verify(() -> {
                    Assertions.assertServiceInvocationException(t, HttpURLConnection.HTTP_FORBIDDEN);
                });
                ctx.completeNow();
            }));
    }

    /**
     * Verifies that the credentials DAO uses a proper index to retrieve credentials by auth-id and type.
     *
     * @param ctx The vert.x test context.
     */
    @Test
    public void testCredentialsDaoUsesIndex(final VertxTestContext ctx) {

        final var tenantId = UUID.randomUUID().toString();
        final var mongoClient = MongoDbTestUtils.getMongoClient();

        final var dto1 = CredentialsDto.forCreation(
                tenantId,
                UUID.randomUUID().toString(),
                List.of(
                        Credentials.createPasswordCredential("device1a", "secret"),
                        Credentials.createPSKCredential("device1b", "shared-secret")),
                UUID.randomUUID().toString());
        final var dto2 = CredentialsDto.forCreation(
                tenantId,
                UUID.randomUUID().toString(),
                List.of(
                        Credentials.createPasswordCredential("device2a", "secret"),
                        Credentials.createPSKCredential("device2b", "shared-secret")),
                UUID.randomUUID().toString());
        final var dto3 = CredentialsDto.forCreation(
                tenantId,
                UUID.randomUUID().toString(),
                List.of(
                        Credentials.createPasswordCredential("device3a", "secret"),
                        Credentials.createPSKCredential("device3b", "shared-secret")),
                UUID.randomUUID().toString());
        final var dto4 = CredentialsDto.forCreation(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                List.of(
                        Credentials.createPasswordCredential("device1a", "secret"),
                        Credentials.createPSKCredential("device1b", "shared-secret")),
                UUID.randomUUID().toString());

        credentialsDao.create(dto1, NoopSpan.INSTANCE.context())
            .compose(ok -> credentialsDao.create(dto2, NoopSpan.INSTANCE.context()))
            .compose(ok -> credentialsDao.create(dto3, NoopSpan.INSTANCE.context()))
            .compose(ok -> credentialsDao.create(dto4, NoopSpan.INSTANCE.context()))
                        .compose(ok -> {
                final var filter = MongoDbDocumentBuilder.builder()
                        .withTenantId(tenantId)
                        .withAuthId("device1a")
                        .withType(CredentialsConstants.SECRETS_TYPE_HASHED_PASSWORD)
                        .document();
                                final var commandRight = new Document()
                                                .append("find", "credentials")
                                                .append("batchSize", 1)
                                                .append("singleBatch", true)
                                                .append("filter", filter)
                                                .append("projection",
                                                                MongoDbBasedCredentialsDao.PROJECTION_CREDS_BY_TYPE_AND_AUTH_ID);
                                final var explain = new Document()
                                                .append("explain", commandRight)
                                                .append("verbosity", "executionStats");
                                final var explainUni = mongoClient.getDatabase(MongoDbTestUtils.MONGO_DB_NAME)
                                                .runCommand(explain,
                                                                ReadPreference.nearest());
                                return Future.fromCompletionStage(explainUni.subscribeAsCompletionStage());
            })
            .onComplete(ctx.succeeding(result -> {
                                final var resultJson = new JsonObject(result);
                if (LOG.isTraceEnabled()) {
                                        LOG.trace("result:{}{}", System.lineSeparator(), resultJson.encodePrettily());
                }
                ctx.verify(() -> {
                                        final var indexScan = (JsonObject) JsonPointer
                                                        .from("/queryPlanner/winningPlan/inputStage/inputStage")
                                                        .queryJson(resultJson);
                    assertThat(indexScan.getString("indexName"))
                        .isEqualTo(MongoDbBasedCredentialsDao.IDX_CREDENTIALS_TYPE_AND_AUTH_ID);
                                        final var executionStats = resultJson.getJsonObject("executionStats",
                                                        new JsonObject());
                    // there are two credentials with auth-id "device1a" and type "hashed-password"
                    assertThat(executionStats.getInteger("totalKeysExamined")).isEqualTo(2);
                    assertThat(executionStats.getInteger("totalDocsExamined")).isEqualTo(2);
                });
                ctx.completeNow();
            }));
    }
}
