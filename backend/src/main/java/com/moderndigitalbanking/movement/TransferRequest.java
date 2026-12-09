package com.moderndigitalbanking.movement;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Accept two owned account identifiers without allowing a submitted owner. */
public record TransferRequest(
        @NotBlank @Pattern(regexp = "[0-9]{1,10}") @JsonDeserialize(using = AmountRequest.StrictString.class) String sourceAccountId,
        @NotBlank @Pattern(regexp = "[0-9]{1,10}") @JsonDeserialize(using = AmountRequest.StrictString.class) String targetAccountId,
        @NotBlank @Pattern(regexp = "[0-9]{1,10}(\\.[0-9]{1,2})?") @JsonDeserialize(using = AmountRequest.StrictString.class) String amount,
        @Size(max = 40) @Pattern(regexp = "[^<>\\p{Cntrl}]*") @JsonDeserialize(using = AmountRequest.StrictString.class) String description) {}
