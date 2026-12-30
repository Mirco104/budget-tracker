package io.github.mirco104.budget.common;

import java.math.BigDecimal;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.deser.jdk.NumberDeserializers.BigDecimalDeserializer;
import tools.jackson.databind.deser.std.StdScalarDeserializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * Decision 231: a decimal of a request with an absurd exponent or length (1E10000000) is a 400 while it is read, because
 * calculating with it would keep the server busy for minutes. The real limit of a field is its @Digits.
 */
@Configuration
public class NumberGuard implements WebMvcConfigurer {

    /** More digits before or after the comma than any field takes. */
    private static final int MOST = 50;

    static boolean fits(BigDecimal value) {
        return Math.abs((long) value.scale()) <= MOST && value.precision() <= 2 * MOST;
    }

    @Bean
    JacksonModule numberGuardModule() {
        return new SimpleModule("number-guard").addDeserializer(BigDecimal.class, new GuardedDecimal());
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, BigDecimal.class, (Converter<String, BigDecimal>) text -> {
            if (text.isBlank()) {
                return null;
            }
            BigDecimal value = new BigDecimal(text.trim());
            if (!fits(value)) {
                throw new IllegalArgumentException("Number out of range");
            }
            return value;
        });
    }

    private static class GuardedDecimal extends StdScalarDeserializer<BigDecimal> {

        GuardedDecimal() {
            super(BigDecimal.class);
        }

        @Override
        public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
            BigDecimal value = BigDecimalDeserializer.instance.deserialize(parser, context);
            if (value != null && !fits(value)) {
                return context.reportInputMismatch(this, "Number out of range");
            }
            return value;
        }
    }
}
