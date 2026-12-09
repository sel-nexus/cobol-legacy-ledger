package com.moderndigitalbanking.accounts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Validate safe account labels and the supported product choices. */
public record CreateAccountRequest(
        @NotBlank(message = "Enter an account name.")
        @Size(min = 1, max = 30, message = "Use 1 to 30 characters.")
        @Pattern(regexp = "^[^<>\\p{Cntrl}]+$", message = "Use a name without markup or control characters.") String name,
        @NotBlank(message = "Choose an account type.")
        @Pattern(regexp = "CHECKING|SAVINGS", message = "Choose checking or savings.") String type) {}
