package com.example.javaproject.common.exception;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * Error response shared by every REST endpoint, including authentication and authorization
 * failures raised by the security filter chain.
 *
 * @param code stable machine-readable error identifier
 * @param message one general, human-readable sentence
 */
@Schema(description = "Standard API error response.")
public record ApiError(
        @Schema(description = "Stable machine-readable error identifier.", example = "VALIDATION_FAILED")
        String code,
        @Schema(description = "General human-readable message.",
                example = "Invalid request: email must be a well-formed email address")
        String message
) {

    /** Response for a request without valid authentication. */
    public static final ApiError UNAUTHORIZED = new ApiError("UNAUTHORIZED", "Authentication is required");

    /** Response for an authenticated request lacking the required role. */
    public static final ApiError FORBIDDEN = new ApiError("FORBIDDEN", "Access is denied");

    /** Response for an unexpected server failure. */
    public static final ApiError INTERNAL_ERROR = new ApiError("INTERNAL_ERROR", "Internal server error");

    /**
     * Builds a generic error for an HTTP status, using the status name as code and its reason
     * phrase as message.
     *
     * @param statusCode HTTP status of the failure
     * @return the generic error for that status
     */
    public static ApiError forStatus(HttpStatusCode statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            return statusCode.is5xxServerError() ? INTERNAL_ERROR : new ApiError("ERROR", "Request failed");
        }
        return switch (status) {
            case UNAUTHORIZED -> UNAUTHORIZED;
            case FORBIDDEN -> FORBIDDEN;
            case INTERNAL_SERVER_ERROR -> INTERNAL_ERROR;
            default -> new ApiError(status.name(), status.getReasonPhrase());
        };
    }
}
