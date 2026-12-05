package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One line of a statement or invoice.
 *
 * @param label  the line's text
 * @param amount its amount with evidence
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record LineItem(String label, FieldValue amount) {

    /** Checks the required parts. */
    public LineItem {
        Checks.notNull("label", label);
        Checks.notNull("amount", amount);
    }
}
