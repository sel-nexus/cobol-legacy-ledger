package com.moderndigitalbanking.movement;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Accept exact decimal money and an optional safe customer description. */
public record AmountRequest(
        @NotBlank @Pattern(regexp = "[0-9]{1,10}(\\.[0-9]{1,2})?", message = "Use a positive amount with at most two decimal places.") @JsonDeserialize(using = StrictString.class) String amount,
        @Size(max = 40) @Pattern(regexp = "[^<>\\p{Cntrl}]*", message = "Do not use markup or control characters.") @JsonDeserialize(using = StrictString.class) String description) {
    /** Reject non-string JSON tokens rather than silently coercing financial inputs. */
    public static class StrictString extends JsonDeserializer<String> {
        /** Read a literal JSON string or report a malformed request. */
        @Override public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING))
                return (String) context.handleUnexpectedToken(String.class, parser);
            return parser.getText();
        }
    }
}
