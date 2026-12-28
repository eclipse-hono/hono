/**
 * Copyright (c) 2022 Contributors to the Eclipse Foundation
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
package org.eclipse.hono.service.tracing;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nonnull;

import org.eclipse.hono.util.AuthenticationConstants;
import org.eclipse.hono.util.Constants;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.extension.trace.jaeger.sampler.JaegerRemoteSamplerProvider;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import io.quarkus.opentelemetry.runtime.OpenTelemetryUtil;
import io.quarkus.opentelemetry.runtime.config.runtime.OTelRuntimeConfig;
import io.quarkus.opentelemetry.runtime.config.runtime.TracesRuntimeConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * A producer for a custom OpenTelemetry Sampler.
 */
@ApplicationScoped
public final class SamplerProducer {

    static final String PROPERTY_OTEL_SERVICE_NAME = "otel.service.name";
    static final String PROPERTY_OTEL_TRACES_SAMPLER = "otel.traces.sampler";
    static final String PROPERTY_OTEL_TRACES_SAMPLER_ARG = "otel.traces.sampler.arg";

    static final String PROPERTY_QUARKUS_OTEL_TRACES_SAMPLER = "quarkus." + PROPERTY_OTEL_TRACES_SAMPLER;
    static final String PROPERTY_QUARKUS_OTEL_TRACES_SAMPLER_ARG = "quarkus." + PROPERTY_OTEL_TRACES_SAMPLER_ARG;

    private static final Logger LOG = LoggerFactory.getLogger(SamplerProducer.class);

    private static final int DEFAULT_MAX_TRACES_PER_SECOND = 1;

    private static final List<String> EVENT_BUS_ADDRESS_PREFIXES_TO_IGNORE = List.of(
            Constants.EVENT_BUS_ADDRESS_NOTIFICATION_PREFIX,
            Constants.EVENT_BUS_ADDRESS_TENANT_TIMED_OUT,
            AuthenticationConstants.EVENT_BUS_ADDRESS_AUTHENTICATION_IN);

    private static final String INVALID_HTTP_REQUEST_SPAN_NAME = "/bad-request"; // see netty
                                                                                 // HttpRequestDecoder.createInvalidMessage()

    private final ConfigProperties otelConfig;

    static class OtelConfigProperties implements ConfigProperties {

        private final String otelServiceName;
        private final Optional<String> otelTracesSampler;
        private final Optional<String> otelTracesSamplerArg;

        OtelConfigProperties(
                final String serviceName,
                final Optional<String> tracesSampler,
                final Optional<String> tracesSamplerArg) {
            this.otelServiceName = serviceName;
            this.otelTracesSampler = tracesSampler;
            this.otelTracesSamplerArg = tracesSamplerArg;
            LOG.debug("using OTEL configuration [{}: {}, {}: {}, {}: {}]",
                    PROPERTY_OTEL_SERVICE_NAME, serviceName,
                    PROPERTY_OTEL_TRACES_SAMPLER, tracesSampler.orElse("N/A"),
                    PROPERTY_OTEL_TRACES_SAMPLER_ARG, tracesSamplerArg.orElse("N/A"));
        }

        @Override
        public String getString(@Nonnull final String name) {
            switch (name) {
            case PROPERTY_OTEL_SERVICE_NAME:
                return otelServiceName;
            case PROPERTY_OTEL_TRACES_SAMPLER:
                return otelTracesSampler.orElse(null);
            default:
                return null;
            }
        }

        @Override
        public Map<String, String> getMap(@Nonnull final String name) {
            switch (name) {
            case PROPERTY_OTEL_TRACES_SAMPLER_ARG:
                return otelTracesSamplerArg
                        .map(s -> s.split(",", -1))
                        .map(keyValueList -> Arrays.asList(keyValueList))
                        .map(keyValueList -> OpenTelemetryUtil.convertKeyValueListToMap(keyValueList))
                        .orElseGet(Map::of);
            default:
                return Map.of();
            }
        }

        @Override
        public Long getLong(@Nonnull final String name) {
            return null;
        }

        @Override
        public List<String> getList(@Nonnull final String name) {
            return Collections.emptyList();
        }

        @Override
        public Integer getInt(@Nonnull final String name) {
            return null;
        }

        @Override
        public Duration getDuration(@Nonnull final String name) {
            return null;
        }

        @Override
        public Double getDouble(@Nonnull final String name) {
            return null;
        }

        @Override
        public Boolean getBoolean(@Nonnull final String name) {
            return null;
        }
    }

    /**
     * Creates a new SamplerProducer based on OTEL configuration.
     *
     * This constructor is used to create OpenTelemetry SDK compatible configuration
     * properties which can be used for creating the Jaeger Remote Sampler.
     *
     * This is necessary because the Quarkus OpenTelemetry extension does not support the Jaeger Remote Sampler
     * provided by the OpenTelemetry SDK out of the box, so we cannot use the configuration properties provided by Quarkus.
     * Sadly, this also means that we cannot use the OTEL configuration objects created by Quarkus' OpenTelemetry extension
     * for creating the Sampler because even if the "jaeger_remote" sampler name would be set using the "otel.traces.sampler" proeprty,
     * Quarkus would filter it out and replace it with the "always_on" sampler by default.
     *
     * Another reason for creating the Sampler manually here using our own configuration properties is that we want to drop spans
     * for certain event bus message prefixes and for invalid HTTP requests, which is not possible using only the functionality provided
     * by the Quarkus OpenTelemetry extension.
     *
     * @param otelTracesSampler The value of the standard OTEL sampler configuration property.
     * @param quarkusOtelTracesSampler The value of the Quarkus specific OTEL sampler configuration property.
     *              This value is considered only if the standard OTEL sampler configuration property is not set.
     * @param otelTracesSamplerArg The value of the standard OTEL sampler argument configuration property.
     * @param quarkusOtelTracesSamplerArg The value of the Quarkus specific OTEL sampler argument configuration property.
     *              This value is considered only if the standard OTEL sampler configuration property is not set.
     * @param otelRuntimeConfig The OTEL configuration created by Quarkus' OpenTelemetry extension. We can safely take
     *              the service name value from this configuration because we have configured Quarkus to prefer
     *              the standard OTEL properties over the Quarkus specific ones in the default Quarkus application properties
     *              defined in Hono's bom/pom.xml file.
     */
    @Inject
    SamplerProducer(
            @ConfigProperty(name = PROPERTY_OTEL_TRACES_SAMPLER) final Optional<String> otelTracesSampler,
            @ConfigProperty(name = PROPERTY_QUARKUS_OTEL_TRACES_SAMPLER) final Optional<String> quarkusOtelTracesSampler,
            @ConfigProperty(name = PROPERTY_OTEL_TRACES_SAMPLER_ARG) final Optional<String> otelTracesSamplerArg,
            @ConfigProperty(name = PROPERTY_QUARKUS_OTEL_TRACES_SAMPLER_ARG) final Optional<String> quarkusOtelTracesSamplerArg,
            final OTelRuntimeConfig otelRuntimeConfig) {
        this.otelConfig = new OtelConfigProperties(
                otelRuntimeConfig.serviceName().orElse("hono-service"),
                otelTracesSampler.or(() -> quarkusOtelTracesSampler),
                otelTracesSamplerArg.or(() -> quarkusOtelTracesSamplerArg));
    }

    /**
     * Creates a custom sampler based configuration properties.
     *
     * @param otelRuntimeConfig The Quarkus specific OTEL configuration properties.
     * @return The sampler.
     */
    @Singleton
    @Produces
    Sampler sampler(final OTelRuntimeConfig otelRuntimeConfig) {
        final String samplerName = otelConfig.getString(PROPERTY_OTEL_TRACES_SAMPLER);

        Sampler sampler = getBaseSampler(samplerName, otelRuntimeConfig);
        sampler = Sampler.parentBased(sampler);
        if (LOG.isInfoEnabled()) {
            LOG.info("using OpenTelemetry Sampler [{}]", sampler.toString());
        }
        sampler = new SamplingPrioritySampler(sampler);

        // drop spans for event bus message prefixes
        final List<String> prefixesOfSpansToDrop = new ArrayList<>(EVENT_BUS_ADDRESS_PREFIXES_TO_IGNORE);
        // drop "/bad-request" spans for invalid HTTP requests
        prefixesOfSpansToDrop.add(INVALID_HTTP_REQUEST_SPAN_NAME);
        return new DropBySpanNamePrefixSampler(sampler, prefixesOfSpansToDrop);
    }

    private Sampler getBaseSampler(final String samplerName, final OTelRuntimeConfig otelRuntimeConfig) {
        switch (samplerName) {
            // see
            // https://opentelemetry.io/docs/reference/specification/sdk-environment-variables/
        case "jaeger_remote", "parentbased_jaeger_remote":
            return jaegerRemoteSampler();
        case "always_on", "parentbased_always_on", "on":
            return Sampler.alwaysOn();
        case "always_off", "parentbased_always_off", "off":
            return Sampler.alwaysOff();
        case "traceidratio", "parentbased_traceidratio", "ratio":
            return traceIdRatioBasedSampler(otelRuntimeConfig.traces());
            // also support rate-limiting sampler directly, i.e. without using Jaeger remote
            // sampler
        case "rate_limiting", "parentbased_rate_limiting", "rate-limiting":
            return rateLimitingSampler(otelRuntimeConfig.traces());
        default:
            LOG.warn("unsupported sampler type [{}], falling back to always_on sampler", samplerName);
            return Sampler.alwaysOn();
        }
    }

    private Sampler jaegerRemoteSampler() {
        return new JaegerRemoteSamplerProvider().createSampler(otelConfig);
    }

    private Sampler traceIdRatioBasedSampler(final TracesRuntimeConfig tracesRuntimeConfig) {
        final Optional<Double> samplerArg = tracesRuntimeConfig.samplerArg()
                .map(s -> {
                    try {
                        return Double.parseDouble(s);
                    } catch (final NumberFormatException e) {
                        LOG.warn("invalid sampler ratio config (will use 1.0)", e);
                        return 1.0d;
                    }
                });

        return Sampler.traceIdRatioBased(samplerArg.orElse(1.0d));
    }

    private RateLimitingSampler rateLimitingSampler(final TracesRuntimeConfig tracesRuntimeConfig) {
        final int tracesPerSecond = tracesRuntimeConfig.samplerArg()
                .map(s -> {
                    try {
                        return Integer.parseInt(s);
                    } catch (final NumberFormatException e) {
                        LOG.warn("invalid sampler rate-limit config (will use {})", DEFAULT_MAX_TRACES_PER_SECOND, e);
                        return DEFAULT_MAX_TRACES_PER_SECOND;
                    }
                })
                .orElse(DEFAULT_MAX_TRACES_PER_SECOND);
        return new RateLimitingSampler(tracesPerSecond);
    }
}
