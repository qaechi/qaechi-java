package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.math.BigDecimal;

/**
 * One extracted value with its evidence.
 *
 * @param value      a {@link String}, a {@link Number} or null. Null means "no evidence found",
 *                   never a guess
 * @param confidence 0 to 1
 * @param provenance where it came from; null when there is no value
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record FieldValue(Object value, @JsonSetter(nulls = Nulls.AS_EMPTY) double confidence, Provenance provenance) {

    /** Checks the value's type and the confidence. */
    public FieldValue {
        if (value != null && !(value instanceof String) && !(value instanceof Number)) {
            throw new IllegalArgumentException("value must be text, a number or null: " + value.getClass().getName());
        }
        if (!(confidence >= 0 && confidence <= 1)) {
            throw new IllegalArgumentException("confidence must be between 0 and 1: " + confidence);
        }
    }

    /**
     * No evidence found.
     *
     * @return a value-less field value with confidence 0
     */
    public static FieldValue missing() {
        return new FieldValue(null, 0, null);
    }

    /**
     * Whether there is a value.
     *
     * @return value is not null
     */
    @JsonIgnore
    public boolean isPresent() {
        return value != null;
    }

    /**
     * The value as text.
     *
     * @return the value's string form, or null
     */
    @JsonIgnore
    public String asText() {
        return value == null ? null : value.toString();
    }

    /**
     * The value as a number.
     *
     * @return the value as an exact decimal, or null when there is none
     * @throws NumberFormatException when the value is text that is not a number
     */
    @JsonIgnore
    public BigDecimal asNumber() {
        if (value == null) {
            return null;
        }
        return value instanceof BigDecimal d ? d : new BigDecimal(value.toString());
    }
}
