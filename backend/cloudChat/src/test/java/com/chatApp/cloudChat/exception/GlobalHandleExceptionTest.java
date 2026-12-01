package com.chatApp.cloudChat.exception;

import com.chatApp.cloudChat.DTO.RegisterRequest;
import com.chatApp.cloudChat.controller.AuthController;
import com.chatApp.cloudChat.service.AuthService;
import com.chatApp.cloudChat.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class GlobalHandleExceptionTest {

    private MockMvc mockMvc;

    @Mock
    private UserService userService;

    @Mock
    private AuthService authService;

    @RestController
    static class TestStubController {
        @GetMapping("/test/not-found")
        public void throwNotFound() {
            throw new UserNotFoundException("User not found with id 42");
        }

        @GetMapping("/test/type-mismatch")
        public String typeMismatch(@RequestParam("id") Long id) {
            return "ok: " + id;
        }

        @GetMapping("/test/server-error")
        public void throwUnexpected() {
            throw new RuntimeException("Sensitive database stacktrace details");
        }
    }

    @BeforeEach
    void setUp() {
        TestStubController testStubController = new TestStubController();

        this.mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService, userService, org.mockito.Mockito.mock(
                        com.chatApp.cloudChat.security.AuthRateLimiter.class)), testStubController)
                .setControllerAdvice(new GlobalHandleException())
                .build();
    }

    @Test
    void shouldReturn404ForResourceNotFoundException() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("User not found with id 42"))
                .andExpect(jsonPath("$.path").value("/test/not-found"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.validationErrors").doesNotExist());
    }

    @Test
    void shouldReturn400WithValidationErrorsMapWhenValidationFails() throws Exception {
        String invalidPayload = """
                {
                    "username": "",
                    "userEmail": "invalid-email",
                    "password": "123"
                }
                """;

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Validation failed for one or more fields"))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/register"))
                .andExpect(jsonPath("$.validationErrors.username").exists())
                .andExpect(jsonPath("$.validationErrors.userEmail").exists())
                .andExpect(jsonPath("$.validationErrors.password").exists());
    }

    @Test
    void registerResponseIsUniformAndRevealsNothingAboutEmailExistence() throws Exception {
        String validPayload = """
                {
                    "username": "johndoe",
                    "userEmail": "test@example.com",
                    "password": "strongPassword123"
                }
                """;

        // Uniform-response policy: register() acknowledges and returns 202 with an empty body
        // and no Location header whether or not the email is already registered (the service
        // silently ignores duplicates), so registration cannot be used as an account-existence
        // oracle.
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$").doesNotExist());
    }

    @Test
    void shouldReturn400ForMalformedJson() throws Exception {
        String malformedJson = "{ \"username\": ";

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(malformedJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Malformed JSON request"))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/register"));
    }

    @Test
    void shouldReturn400ForArgumentTypeMismatch() throws Exception {
        mockMvc.perform(get("/test/type-mismatch").param("id", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("Parameter 'id' must be of type 'Long'")))
                .andExpect(jsonPath("$.path").value("/test/type-mismatch"));
    }

    @Test
    void shouldSanitize500InternalServerErrorWithoutLeakingStackTrace() throws Exception {
        mockMvc.perform(get("/test/server-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("An unexpected internal server error occurred."))
                .andExpect(jsonPath("$.path").value("/test/server-error"))
                .andExpect(jsonPath("$.stackTrace").doesNotExist())
                .andExpect(jsonPath("$.message", not(containsString("Sensitive database stacktrace details"))));
    }
}
