package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.List;

/**
 * The check of every quote against the source.
 *
 * @param checked      how many quotes were checked
 * @param notInSource  paths of values whose quote was not found, for example {@code fields.po}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuoteCheck(@JsonSetter(nulls = Nulls.AS_EMPTY) int checked, List<String> notInSource) {

    /** Fills in an empty list. */
    public QuoteCheck {
        notInSource = notInSource == null ? List.of() : List.copyOf(notInSource);
    }
}
