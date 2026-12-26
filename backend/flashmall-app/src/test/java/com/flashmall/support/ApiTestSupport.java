package com.flashmall.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

public abstract class ApiTestSupport {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    protected String registerUser() throws Exception {
        String username = uniqueUsername();
        String phone = uniquePhone();
        sendRegisterSmsCode(phone);
        expectOk(post("/api/auth/register"), null,
                Map.of("username", username, "phone", phone, "smsCode", "111111",
                        "password", "pass1234"), 200);
        return username;
    }

    protected String uniquePhone() {
        return "13" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000));
    }

    protected void sendRegisterSmsCode(String phone) throws Exception {
        expectOk(post("/api/auth/sms-code"), null, Map.of("phone", phone), 200);
    }

    protected JsonNode login(String username, String password) throws Exception {
        return expectOk(post("/api/auth/login"), null,
                Map.of("username", username, "password", password), 200).get("data");
    }

    protected String loginToken(String username, String password) throws Exception {
        return login(username, password).get("accessToken").asText();
    }

    protected String adminToken() throws Exception {
        return loginToken("admin", "admin123");
    }

    protected String uniqueUsername() {
        return "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    protected JsonNode expectOk(MockHttpServletRequestBuilder request, String token, Object body, int expectedStatus)
            throws Exception {
        JsonNode response = perform(request, token, body, expectedStatus);
        assertThat(response.get("code").asInt()).isZero();
        assertThat(response.get("message").asText()).isEqualTo("OK");
        return response;
    }

    protected JsonNode okData(MockHttpServletRequestBuilder request, String token, Object body)
            throws Exception {
        return expectOk(request, token, body, 200).get("data");
    }

    /**
     * Submits an order asynchronously with a fresh Idempotency-Key and waits until the MQ consumer
     * has persisted it, returning the full OrderView.
     */
    protected JsonNode createOrderAndAwait(String token, Object body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/orders")
                .header("Idempotency-Key", "test-" + UUID.randomUUID());
        JsonNode accepted = okData(request, token, body);
        return awaitOrderCreated(token, accepted.get("orderNo").asText());
    }

    protected JsonNode awaitOrderCreated(String token, String orderNo) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            JsonNode submission = okData(get("/api/orders/submissions/" + orderNo), token, null);
            if (submission.hasNonNull("id")) {
                return okData(get("/api/orders/" + submission.get("id").asLong()), token, null);
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Order was not persisted by MQ consumer in time: " + orderNo);
    }

    protected void expectError(MockHttpServletRequestBuilder request, String token, int expectedStatus,
                               int expectedCode, String expectedMessage) throws Exception {
        expectError(request, token, expectedStatus, expectedCode, expectedMessage, null);
    }

    protected void expectError(MockHttpServletRequestBuilder request, String token, int expectedStatus,
                               int expectedCode, String expectedMessage, Object body) throws Exception {
        JsonNode response = perform(request, token, body, expectedStatus);
        assertThat(response.get("code").asInt()).isEqualTo(expectedCode);
        assertThat(response.get("message").asText()).isEqualTo(expectedMessage);
        assertThat(response.has("data")).isFalse();
    }

    protected JsonNode perform(MockHttpServletRequestBuilder request, String token, Object body, int expectedStatus)
            throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
        }
        String content = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").isNumber())
                .andExpect(jsonPath("$.message").isString())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(content);
    }
}
