package com.example.javaproject.auth.controller;

import com.example.javaproject.auth.service.EmailAlreadyRegisteredException;
import com.example.javaproject.auth.service.InvalidPasswordException;
import com.example.javaproject.category.service.CategoryCodeAlreadyExistsException;
import com.example.javaproject.category.service.CategoryNotFoundException;
import com.example.javaproject.dispute.service.DisputeAlreadyReviewedException;
import com.example.javaproject.dispute.service.DisputeNotFoundException;
import com.example.javaproject.dispute.service.DuplicateOpenDisputeException;
import com.example.javaproject.dispute.service.InvalidDisputeDecisionException;
import com.example.javaproject.dispute.service.WarningNotActiveException;
import com.example.javaproject.dispute.service.WarningNotFoundException;
import com.example.javaproject.phonenumber.service.InvalidPhoneNumberException;
import com.example.javaproject.report.service.CategoryNotAvailableException;
import com.example.javaproject.report.service.IncidentDateInFutureException;
import com.example.javaproject.report.service.ReporterNotFoundException;
import com.example.javaproject.warning.service.InvalidSyncTimeException;
import io.swagger.v3.oas.annotations.media.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Comparator;
import java.util.stream.Collectors;

/**
 * Converts application exceptions into the API's single error format: a stable code and one
 * general, human-readable sentence. Internal details such as exception messages from libraries or
 * stack traces are never returned to the client.
 */
@RestControllerAdvice
public class AuthExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(AuthExceptionHandler.class);

    /**
     * Creates the centralized API exception handler.
     */
    public AuthExceptionHandler() {
    }

    /**
     * Maps duplicate email registration to an HTTP conflict response.
     *
     * @param exception duplicate-email failure
     * @return the API error response
     */
    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    ResponseEntity<ApiError> handleDuplicateEmail(EmailAlreadyRegisteredException exception) {
        return error(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", exception.getMessage());
    }

    /**
     * Maps an invalid password to a client-error response.
     *
     * @param exception password validation failure
     * @return the API error response
     */
    @ExceptionHandler(InvalidPasswordException.class)
    ResponseEntity<ApiError> handleInvalidPassword(InvalidPasswordException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", exception.getMessage());
    }

    /**
     * Maps an invalid phone number, in a report or a manual check, to a client-error response.
     *
     * @param exception phone-number validation failure
     * @return the API error response
     */
    @ExceptionHandler(InvalidPhoneNumberException.class)
    ResponseEntity<ApiError> handleInvalidPhoneNumber(InvalidPhoneNumberException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_PHONE_NUMBER", exception.getMessage());
    }

    /**
     * Maps a future incident date to a client-error response.
     *
     * @param exception incident-date validation failure
     * @return the API error response
     */
    @ExceptionHandler(IncidentDateInFutureException.class)
    ResponseEntity<ApiError> handleFutureIncidentDate(IncidentDateInFutureException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REPORT", exception.getMessage());
    }

    /**
     * Maps a missing or inactive category to a not-found response.
     *
     * @param exception category lookup failure
     * @return the API error response
     */
    @ExceptionHandler({CategoryNotAvailableException.class, CategoryNotFoundException.class})
    ResponseEntity<ApiError> handleMissingCategory(RuntimeException exception) {
        return error(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", exception.getMessage());
    }

    /**
     * Maps a duplicate category code to a conflict response.
     *
     * @param exception duplicate-code failure
     * @return the API error response
     */
    @ExceptionHandler(CategoryCodeAlreadyExistsException.class)
    ResponseEntity<ApiError> handleDuplicateCategoryCode(CategoryCodeAlreadyExistsException exception) {
        return error(HttpStatus.CONFLICT, "CATEGORY_CODE_ALREADY_EXISTS", exception.getMessage());
    }

    /**
     * Maps a missing authenticated account to an unauthorized response.
     *
     * @param exception account lookup failure
     * @return the API error response
     */
    @ExceptionHandler(ReporterNotFoundException.class)
    ResponseEntity<ApiError> handleMissingReporter(ReporterNotFoundException exception) {
        return error(HttpStatus.UNAUTHORIZED, "ACCOUNT_NOT_FOUND", exception.getMessage());
    }

    /**
     * Maps an invalid warning synchronization timestamp to a client-error response.
     *
     * @param exception invalid timestamp failure
     * @return the API error response
     */
    @ExceptionHandler(InvalidSyncTimeException.class)
    ResponseEntity<ApiError> handleInvalidSyncTime(InvalidSyncTimeException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_SYNC_TIME", exception.getMessage());
    }

    /**
     * Maps dispute state conflicts to an HTTP conflict response.
     *
     * @param exception dispute state conflict
     * @return the API error response
     */
    @ExceptionHandler({WarningNotActiveException.class, DisputeAlreadyReviewedException.class,
            DuplicateOpenDisputeException.class})
    ResponseEntity<ApiError> handleDisputeConflict(RuntimeException exception) {
        return error(HttpStatus.CONFLICT, "DISPUTE_CONFLICT", exception.getMessage());
    }

    /**
     * Maps missing dispute resources to a not-found response.
     *
     * @param exception resource lookup failure
     * @return the API error response
     */
    @ExceptionHandler({WarningNotFoundException.class, DisputeNotFoundException.class})
    ResponseEntity<ApiError> handleDisputeResourceNotFound(RuntimeException exception) {
        return error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", exception.getMessage());
    }

    /**
     * Maps an unsupported dispute decision to a client-error response.
     *
     * @param exception invalid decision failure
     * @return the API error response
     */
    @ExceptionHandler(InvalidDisputeDecisionException.class)
    ResponseEntity<ApiError> handleInvalidDisputeDecision(InvalidDisputeDecisionException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_DISPUTE_DECISION", exception.getMessage());
    }

    /**
     * Maps authentication failures without disclosing which credential was invalid.
     *
     * @return the API error response
     */
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> handleAuthenticationFailure() {
        return error(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
    }

    /**
     * Maps a method-security denial raised inside a controller to a forbidden response.
     *
     * @return the API error response
     */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> handleAccessDenied() {
        return error(HttpStatus.FORBIDDEN, ApiError.FORBIDDEN.code(), ApiError.FORBIDDEN.message());
    }

    /**
     * Maps bean-validation failures to one message listing each invalid field, ordered by field name.
     *
     * @param exception request validation failure
     * @return the API error response, for example {@code "Invalid request: email must be a well-formed email address"}
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> handleValidationFailure(MethodArgumentNotValidException exception) {
        String details = exception.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(fieldError -> fieldError.getField() + " "
                        + (fieldError.getDefaultMessage() == null ? "is invalid" : fieldError.getDefaultMessage()))
                .distinct()
                .collect(Collectors.joining("; "));
        String message = details.isEmpty() ? "Invalid request" : "Invalid request: " + details;
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }

    /**
     * Maps a missing or unparsable request body, such as malformed JSON, an unknown enum value or a
     * wrongly formatted date, to a client-error response. The parser message is not returned because
     * it can expose internal type names.
     *
     * @return the API error response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadableBody() {
        return error(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Request body is missing or malformed");
    }

    /**
     * Maps a path variable or query parameter that cannot be converted to its expected type to a
     * client-error response.
     *
     * @param exception parameter conversion failure
     * @return the API error response naming the invalid parameter
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> handleParameterTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER",
                "Invalid value for parameter " + exception.getName());
    }

    /**
     * Maps every remaining exception. Spring MVC errors that carry an HTTP status (unknown route,
     * unsupported method or media type, missing parameter) keep that status with a generic message.
     * Anything else is an unexpected failure: it is logged with its stack trace and reported to the
     * client only as an internal error.
     *
     * @param exception unhandled failure
     * @return the API error response
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception exception) {
        if (exception instanceof ErrorResponse errorResponse) {
            ApiError body = ApiError.forStatus(errorResponse.getStatusCode());
            return ResponseEntity.status(errorResponse.getStatusCode()).body(body);
        }
        logger.error("Unhandled exception while processing request", exception);
        return ResponseEntity.internalServerError().body(ApiError.INTERNAL_ERROR);
    }

    private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiError(code, message));
    }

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
}
