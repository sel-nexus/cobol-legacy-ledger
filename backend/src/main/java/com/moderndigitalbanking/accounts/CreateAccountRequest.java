package com.moderndigitalbanking.accounts;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Validate safe account labels and the supported product choices. */
public record CreateAccountRequest(
        @NotBlank(message = "Enter an account name.")
        @Size(min = 1, max = 30, message = "Use 1 to 30 characters.")
        @Pattern(regexp = "^[^<>\\p{Cntrl}]+$", message = "Use a name without markup or control characters.")
        @JsonDeserialize(using = StrictString.class) String name,
        @NotBlank(message = "Choose an account type.")
        @Pattern(regexp = "CHECKING|SAVINGS", message = "Choose checking or savings.")
        @JsonDeserialize(using = StrictString.class) String type) {
    /** Reject non-string JSON fields instead of silently coercing account inputs. */
    public static class StrictString extends JsonDeserializer<String> {
        /** Read a literal JSON string or report a malformed request. */
        @Override public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING))
                return (String) context.handleUnexpectedToken(String.class, parser);
            return parser.getText();
        }
    }
}
