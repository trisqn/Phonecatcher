package com.example.javaproject.warning.controller;

import com.example.javaproject.auth.controller.AuthExceptionHandler;
import com.example.javaproject.warning.dto.PhoneNumberCheckResponse;
import com.example.javaproject.warning.service.WarningQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes the public manual check of a single phone number.
 */
@RestController
@Tag(name = "Warnings", description = "Public warning information generated from community reports.")
public class PhoneNumberCheckController {

    private final WarningQueryService warningQueryService;

    /**
     * Creates the controller with its warning query service.
     *
     * @param warningQueryService warning lookup operations
     */
    public PhoneNumberCheckController(WarningQueryService warningQueryService) {
        this.warningQueryService = warningQueryService;
    }

    /**
     * Checks whether a phone number has an active warning.
     *
     * @param phoneNumber number including its international calling code, for example {@code +37255512345}
     * @return the normalized number and its active warning, if any
     */
    @GetMapping("/api/v1/phone-numbers/{phoneNumber}/warning")
    @Operation(
            summary = "Check a phone number",
            description = "Public manual check. The number must include its international calling code (+372...); "
                    + "spaces and dashes are allowed. The number is in the path so that a leading + is not turned "
                    + "into a space by query-string decoding. Returns 200 with warning = null when the number has no "
                    + "active warning; that does not mean the number is safe. Reporter identities and report "
                    + "descriptions are never included.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Check result; warning is null if there is no active warning"),
                    @ApiResponse(responseCode = "400", description = "Not a valid international phone number",
                            content = @Content(schema = @Schema(implementation = AuthExceptionHandler.ApiError.class)))
            })
    public PhoneNumberCheckResponse checkPhoneNumber(
            @Parameter(description = "Phone number including the international calling code", example = "+37255512345")
            @PathVariable String phoneNumber
    ) {
        return warningQueryService.checkPhoneNumber(phoneNumber);
    }
}
