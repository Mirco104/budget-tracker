package io.github.mirco104.budget.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Field;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Decision 231: a number like 1E10000000 is short to send but takes minutes to calculate with, so none gets that far. */
@SpringBootTest
@Transactional
class NumberLimitsTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private MockMvc mockMvc;

    @BeforeEach
    void signIn() {
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-n@example.test"));
    }

    @Test
    void everyDecimalOfARequestHasALimit() {
        List<String> missing = new ArrayList<>();
        for (HandlerMethod method : handlerMapping.getHandlerMethods().values()) {
            if (!method.getBeanType().getName().startsWith("io.github.mirco104")) {
                continue;
            }
            for (Parameter parameter : method.getMethod().getParameters()) {
                String name = method.getBeanType().getSimpleName() + "." + method.getMethod().getName() + " " + parameter.getName();
                if (parameter.getType() == BigDecimal.class && !parameter.isAnnotationPresent(Digits.class)) {
                    missing.add(name);
                } else if (parameter.isAnnotationPresent(RequestBody.class)) {
                    check(parameter.getType(), parameter.isAnnotationPresent(Valid.class), name, missing, new HashSet<>());
                }
            }
        }
        assertThat(missing).isEmpty();
    }

    /** valid: whether Bean Validation reaches the type; without it a limit in it has no effect. */
    private static void check(Class<?> type, boolean valid, String path, List<String> missing, Set<Class<?>> seen) {
        if (!type.isRecord() || !seen.add(type)) {
            return;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            String name = path + "." + component.getName();
            Field field = field(type, component.getName());
            if (component.getType() == BigDecimal.class) {
                if (!field.isAnnotationPresent(Digits.class)) {
                    missing.add(name);
                } else if (!valid) {
                    missing.add(name + " (not validated)");
                }
            }
            boolean deeper = field.isAnnotationPresent(Valid.class);
            check(component.getType(), valid && deeper, name, missing, seen);
            if (field.getAnnotatedType() instanceof AnnotatedParameterizedType parameterized) {
                for (AnnotatedType argument : parameterized.getAnnotatedActualTypeArguments()) {
                    if (argument.getType() instanceof Class<?> element) {
                        check(element, valid && (deeper || argument.isAnnotationPresent(Valid.class)), name + "[]", missing, seen);
                    }
                }
            }
        }
    }

    private static Field field(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/api/distribution | {'amount': %s, 'parts': []}",
            "/api/distribution | {'amount': 100, 'parts': [{'percent': %s}]}",
            "/api/distribution | {'amount': 100, 'parts': [{'euro': %s}]}",
            "/api/projection | {'monthly': %s}",
            "/api/transactions | {'amount': %s, 'description': 'Test', 'date': '2026-10-01'}"})
    void aHugeNumberInTheBodyIsRejectedAtOnce(String url, String body) {
        for (String number : List.of("1E10000000", "-1E10000000", "1E-10000000", "'1E10000000'", "1E40", "1" + "0".repeat(900))) {
            assertTimeout(Duration.ofSeconds(2), () -> mockMvc.perform(post(url)
                    .contentType(MediaType.APPLICATION_JSON).content(body.formatted(number).replace('\'', '"')))
                    .andExpect(status().isBadRequest()), number);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"1E10000000", "1E-10000000", "1E40"})
    void aHugeNumberInTheAddressIsRejectedAtOnce(String number) {
        assertTimeout(Duration.ofSeconds(2), () -> {
            mockMvc.perform(get("/api/security-trades/matches").param("assetId", "1").param("kind", "BUY")
                    .param("date", "2026-10-01").param("units", number).param("price", "1")).andExpect(status().isBadRequest());
            mockMvc.perform(get("/api/booking-suggestion").param("text", "Test").param("amount", number))
                    .andExpect(status().isBadRequest());
        });
    }
}
