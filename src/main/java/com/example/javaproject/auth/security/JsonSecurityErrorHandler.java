package com.example.javaproject.auth.security;

import com.example.javaproject.auth.controller.AuthExceptionHandler.ApiError;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Writes 401 and 403 responses raised by the security filter chain in the standard
 * {@link ApiError} format. The standard bearer-token handlers still set the status and the
 * {@code WWW-Authenticate} header; this class only adds the general one-sentence body.
 */
public class JsonSecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final AuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
    private final AccessDeniedHandler bearerAccessDeniedHandler = new BearerTokenAccessDeniedHandler();
    private final ObjectMapper objectMapper;

    /**
     * Creates the handler.
     *
     * @param objectMapper JSON mapper used to serialize the error body
     */
    public JsonSecurityErrorHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Responds 401 to a request without a valid access token.
     *
     * @param request rejected request
     * @param response response to write
     * @param exception authentication failure; its details are not exposed
     * @throws IOException if the body cannot be written
     * @throws ServletException if the bearer-token entry point fails
     */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException exception) throws IOException, ServletException {
        bearerEntryPoint.commence(request, response, exception);
        writeBody(response, ApiError.UNAUTHORIZED);
    }

    /**
     * Responds 403 to an authenticated request lacking the required role.
     *
     * @param request rejected request
     * @param response response to write
     * @param exception authorization failure; its details are not exposed
     * @throws IOException if the body cannot be written
     * @throws ServletException if the bearer-token access-denied handler fails
     */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException, ServletException {
        bearerAccessDeniedHandler.handle(request, response, exception);
        writeBody(response, ApiError.FORBIDDEN);
    }

    private void writeBody(HttpServletResponse response, ApiError body) throws IOException {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
