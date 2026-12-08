package com.example.javaproject.common.web;

import com.example.javaproject.auth.controller.AuthController;
import com.example.javaproject.auth.dto.LoginRequest;
import com.example.javaproject.auth.security.SecurityConfig;
import com.example.javaproject.auth.service.AuthService;
import com.example.javaproject.dispute.controller.DisputeController;
import com.example.javaproject.dispute.service.DisputeService;
import com.example.javaproject.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, DisputeController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = "app.jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1sb2NhbC10ZXN0cy0zMg==")
class ApiErrorHandlingTest {

    private static final String VALID_CREDENTIALS = """
            {"email": "person@example.com", "password": "StrongPassword123!"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private DisputeService disputeService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void malformedJsonOnPublicEndpointReturnsBadRequestInsteadOfUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"person@example.com\", "))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                        {"code": "MALFORMED_REQUEST", "message": "Request body is missing or malformed"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void missingRequestBodyReturnsMalformedRequestError() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void invalidFieldIsDescribedInsideTheMessage() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"not-an-email\", \"password\": \"StrongPassword123!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value(containsString("Invalid request: email ")))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist());
    }

    @Test
    @WithMockUser
    void nonNumericPathVariableReturnsInvalidParameterError() throws Exception {
        mockMvc.perform(post("/api/v1/warnings/not-a-number/disputes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"The number belongs to my bank.\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter warningId"));
    }

    @Test
    void protectedEndpointWithoutTokenReturnsGeneralUnauthorizedBody() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"))
                .andExpect(content().json("""
                        {"code": "UNAUTHORIZED", "message": "Authentication is required"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void invalidAccessTokenReturnsGeneralUnauthorizedBody() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @WithMockUser(roles = "USER")
    void regularUserOnModerationEndpointReturnsGeneralForbiddenBody() throws Exception {
        mockMvc.perform(get("/api/v1/moderation/disputes"))
                .andExpect(status().isForbidden())
                .andExpect(content().json("""
                        {"code": "FORBIDDEN", "message": "Access is denied"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void optimisticLockingConflictReturnsConflictInsteadOfInternalError() throws Exception {
        given(authService.login(any(LoginRequest.class)))
                .willThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException("Warning", 1L));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREDENTIALS))
                .andExpect(status().isConflict())
                .andExpect(content().json("""
                        {"code": "CONCURRENT_MODIFICATION",
                         "message": "The resource was changed by another request; reload it and try again"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void unexpectedFailureReturnsInternalErrorWithoutDetails() throws Exception {
        given(authService.login(any(LoginRequest.class)))
                .willThrow(new IllegalStateException("database password is hunter2"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREDENTIALS))
                .andExpect(status().isInternalServerError())
                .andExpect(content().json("""
                        {"code": "INTERNAL_ERROR", "message": "Internal server error"}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void unsupportedMediaTypeKeepsItsStatusWithGeneralBody() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }
}
