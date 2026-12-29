/*******************************************************************************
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

package org.eclipse.hono.deviceregistry.mongodb.utils;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.util.Base64;

import org.apache.commons.codec.binary.Base16;
import org.bson.Document;
import org.eclipse.hono.deviceregistry.mongodb.config.MongoAuthProviderOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.quarkus.mongodb.reactive.ReactiveMongoClient;
import io.quarkus.mongodb.reactive.ReactiveMongoCollection;
import io.quarkus.mongodb.reactive.ReactiveMongoDatabase;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import io.vertx.ext.auth.authentication.UsernamePasswordCredentials;
import io.vertx.ext.auth.impl.hash.PBKDF2;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;

/**
 * Tests verifying behavior of {@link MongoAuthenticationImpl}.
 */
@ExtendWith(VertxExtension.class)
@ExtendWith(MockitoExtension.class)
public class MongoAuthenticationImplTest {

    private static final String EXISTING_USER = "test-client";
    private static final String CORRECT_PASSWORD = "sauce";
    private static final String SALT = "secret";
    // the (uppercase) Hex representation of the PBKDF2 SHA-512 digest of "secretsauce" (SALT + CORRECT_PASSWORD)
    // created using https://stuff.birkenstab.de/pbkdf2/
    private static final String PBKDF2_HASH_HEX_ENCODED = "5905BFCF36F5852A0E75B9D0727F3E26FD9701FD3C6A182F360EBD1FBFD321A8E1D7E392AEA7D8AF84B445186C86532E22D99892DE5EE95C86C0783198AA9840";

    private static final String SALT_FIELD = "spice";
    private static final String USERNAME_FIELD = "login";
    private static final String PASSWORD_FIELD = "pwdHash";

    @Mock
    private ReactiveMongoClient mongoClient;

    @Mock
    private ReactiveMongoDatabase userDatabase;

    @Mock
    private ReactiveMongoCollection<Document> userCollection;

    @Mock
    private MongoAuthProviderOptions options;

    private void givenALegacyHashingStrategy() {
        when(options.hashAlgorithm()).thenReturn(java.util.Optional.of(io.vertx.ext.auth.mongo.HashAlgorithm.PBKDF2));
        when(options.saltStyle()).thenReturn(java.util.Optional.of(io.vertx.ext.auth.mongo.HashSaltStyle.COLUMN));
        when(options.saltField()).thenReturn(java.util.Optional.of(SALT_FIELD));
    }

    private Document legacyUserOnRecord() {
        return new Document()
            .append(USERNAME_FIELD, EXISTING_USER)
            .append(SALT_FIELD, SALT)
            .append(PASSWORD_FIELD, PBKDF2_HASH_HEX_ENCODED);
    }

    /**
     * Creates a standard user document with a PBKDF2 hashed password in PHC format.
     *
     * @see <a href="https://c2sp.org/phc-strings">PHC strings</a>
     * @return The document containing the user's hashed password.
     */
    private Document standardUserOnRecord() {
        final var base64EncodedSalt = Base64.getEncoder().encodeToString(SALT.getBytes());
        final var bytes = new Base16(false).decode(PBKDF2_HASH_HEX_ENCODED);
        final var base64EncodedHash = Base64.getEncoder().withoutPadding().encodeToString(bytes);
        return new Document()
            .append(USERNAME_FIELD, EXISTING_USER)
            .append(
                PASSWORD_FIELD,
                "$%s$%s$%s$".formatted(new PBKDF2().id(), base64EncodedSalt, base64EncodedHash));
    }

    @BeforeEach
    void setUpMongoClient() {
        when(mongoClient.getDatabase(anyString())).thenReturn(userDatabase);
        when(userDatabase.getCollection(anyString())).thenReturn(userCollection);
        when(options.databaseName()).thenReturn("userDb");
        when(options.collectionName()).thenReturn("userCollection");
        when(options.usernameField()).thenReturn(USERNAME_FIELD);
        lenient().when(options.passwordField()).thenReturn(PASSWORD_FIELD);

    }

    @Test
    void testAuthenticateWithLegacyHashingStrategySucceeds(final VertxTestContext ctx, final Vertx vertx) {
        givenALegacyHashingStrategy();

        final var userOnRecord = legacyUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, CORRECT_PASSWORD))
            .onComplete(ctx.succeedingThenComplete());
    }

    @Test
    void testAuthenticateWithLegacyHashingStrategyFailsForWrongPassword(final VertxTestContext ctx, final Vertx vertx) {
        givenALegacyHashingStrategy();

        final var userOnRecord = legacyUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, "wrongPassword"))
            .onComplete(ctx.failingThenComplete());
    }

    @Test
    void testAuthenticateWithLegacyHashingStrategyFailsForUnknownUser(final VertxTestContext ctx, final Vertx vertx) {
        givenALegacyHashingStrategy();

        final Uni<Document> userNotFound = io.smallrye.mutiny.Uni.createFrom().nullItem();
        when(userCollection.find(any(Document.class))).thenReturn(userNotFound.toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials("unknown-client", CORRECT_PASSWORD))
            .onComplete(ctx.failingThenComplete());
    }

    @Test
    void testAuthenticateWithLegacyHashingStrategySucceedsForPhcPasswordHash(final VertxTestContext ctx, final Vertx vertx) {

        givenALegacyHashingStrategy();

        // and a user on record with a PHC password hash
        final var userOnRecord = standardUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        // THEN authentication succeeds
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, CORRECT_PASSWORD))
            .onComplete(ctx.succeedingThenComplete());
    }

    @Test
    void testAuthenticateWithStandardHashingStrategySucceeds(final VertxTestContext ctx, final Vertx vertx) {

        final var userOnRecord = standardUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, CORRECT_PASSWORD))
            .onComplete(ctx.succeedingThenComplete());
    }

    @Test
    void testAuthenticateWithStandardHashingStrategyFailsForWrongPassword(final VertxTestContext ctx, final Vertx vertx) {

        final var userOnRecord = standardUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, "wrongPassword"))
            .onComplete(ctx.failingThenComplete());
    }

    @Test
    void testAuthenticateWithStandardHashingStrategyFailsForUnknownUser(final VertxTestContext ctx, final Vertx vertx) {

        final Uni<Document> userNotFound = io.smallrye.mutiny.Uni.createFrom().nullItem();
        when(userCollection.find(any(Document.class))).thenReturn(userNotFound.toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        auth.authenticate(new UsernamePasswordCredentials("unknown-client", CORRECT_PASSWORD))
            .onComplete(ctx.failingThenComplete());
    }

    @Test
    void testAuthenticateWithStandardHashingStrategyFailsForLegacyPasswordHash(final VertxTestContext ctx, final Vertx vertx) {

        // GIVEN a user on record with a legacy password hash
        final var userOnRecord = legacyUserOnRecord();
        when(userCollection.find(argThat((Document filter) -> filter.getString(USERNAME_FIELD).equals(EXISTING_USER))))
            .thenReturn(io.smallrye.mutiny.Uni.createFrom().item(userOnRecord).toMulti());

        final var auth = new MongoAuthenticationImpl(vertx, mongoClient, options);
        // THEN authentication fails even if the correct password is provided
        auth.authenticate(new UsernamePasswordCredentials(EXISTING_USER, CORRECT_PASSWORD))
            .onComplete(ctx.failingThenComplete());
    }
}
