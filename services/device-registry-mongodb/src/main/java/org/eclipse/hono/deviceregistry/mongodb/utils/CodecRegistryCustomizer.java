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
package org.eclipse.hono.deviceregistry.mongodb.utils;

import org.bson.codecs.BooleanCodec;
import org.bson.codecs.BsonDocumentCodec;
import org.bson.codecs.DocumentCodec;
import org.bson.codecs.DoubleCodec;
import org.bson.codecs.IntegerCodec;
import org.bson.codecs.LongCodec;
import org.bson.codecs.StringCodec;
import org.bson.codecs.configuration.CodecRegistries;
import org.bson.codecs.configuration.CodecRegistry;

import com.mongodb.MongoClientSettings;

import io.quarkus.mongodb.runtime.MongoClientCustomizer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.mongo.impl.codec.json.JsonObjectCodec;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * Sets the MongoDB CodecRegistry to the same value as the vertx-mongodb-client does.
 *
 * This ensures that the MongoDB client created by Quarkus has the same behavior when mapping vert.x JsonObject
 * instances to MongoDB BSON documents as the one created by the vert.x MongoDB client extension. This
 * makes sure that the new DAOs built on top of the Quarkus MongoDB client behave consistently with the
 * original vert.x MongoDB client based DAOs.
 */
@ApplicationScoped
public class CodecRegistryCustomizer implements MongoClientCustomizer {

    // This is copied from io.vertx.ext.mongo.impl.config.MongoClientOptionsParser
    // in order to use the same CodecRegistry as the vertx-mongodb-client.
    private static final CodecRegistry commonCodecRegistry = CodecRegistries.fromCodecs(
        new StringCodec(),
        new IntegerCodec(),
        new BooleanCodec(),
        new DoubleCodec(),
        new LongCodec(),
        new BsonDocumentCodec(),
        new DocumentCodec());

    @Override
    public MongoClientSettings.Builder customize(final MongoClientSettings.Builder builder) {
        return builder.codecRegistry(CodecRegistries.fromRegistries(
                commonCodecRegistry,
                CodecRegistries.fromCodecs(new JsonObjectCodec(new JsonObject()))));
    }
}
