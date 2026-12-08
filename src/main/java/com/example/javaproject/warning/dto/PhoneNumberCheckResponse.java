package com.example.javaproject.warning.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Result of a manual phone-number check.
 *
 * @param phoneNumber the checked number, normalized to E.164
 * @param warning the number's active warning, or {@code null} if it has none
 */
@Schema(description = "Result of a manual phone-number check. A missing warning does not mean the number is safe.")
public record PhoneNumberCheckResponse(
        @Schema(description = "Checked number normalized to E.164.", example = "+37255512345")
        String phoneNumber,
        @Schema(description = "Active warning for the number, or null if there is none.", nullable = true)
        WarningResponse warning
) {
}
