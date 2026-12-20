package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A field the caller wants extracted.
 *
 * @param name        identifier, {@code [A-Za-z_][A-Za-z0-9_]{0,63}}
 * @param kind        {@link #TEXT} (default), {@link #INTEGER}, {@link #NUMBER} or {@link #DATE}
 * @param description what the field means, at most 500 characters; helps the model route
 * @param sensitive   true when the value itself is personal data, such as an ID number: the parser
 *                    covers the ID numbers it finds in the value as well as in the quote before it
 *                    stores the result. Names and addresses are not covered. Since 1.3 (contract 1.4)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record FieldSpec(String name, String kind, String description,
                        @JsonSetter(nulls = Nulls.AS_EMPTY) boolean sensitive) {

    /** Free text. */
    public static final String TEXT = "text";
    /** A whole number. */
    public static final String INTEGER = "integer";
    /** A decimal number. */
    public static final String NUMBER = "number";
    /** A date. */
    public static final String DATE = "date";

    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");
    private static final Set<String> KINDS = Set.of(TEXT, INTEGER, NUMBER, DATE);

    /** Checks the name and kind; fills in the defaults. */
    public FieldSpec {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("field name must match [A-Za-z_][A-Za-z0-9_]{0,63}: " + name);
        }
        kind = kind == null ? TEXT : kind;
        if (!KINDS.contains(kind)) {
            throw new IllegalArgumentException("field kind must be one of " + KINDS + ": " + kind);
        }
        description = Checks.max("description", description == null ? "" : description, 500);
    }

    /**
     * A field that is not sensitive, as before contract 1.4.
     *
     * @param name        the field name
     * @param kind        the kind, {@link #TEXT} when null
     * @param description what the field means
     */
    public FieldSpec(String name, String kind, String description) {
        this(name, kind, description, false);
    }

    /**
     * The same field, marked sensitive: ID numbers in its value are covered in the stored result.
     *
     * @return the field with {@code sensitive} set
     */
    public FieldSpec asSensitive() {
        return new FieldSpec(name, kind, description, true);
    }

    /**
     * A text field without a description.
     *
     * @param name the field name
     * @return the field
     */
    public static FieldSpec text(String name) {
        return new FieldSpec(name, TEXT, "");
    }

    /**
     * A field of the given kind.
     *
     * @param name the field name
     * @param kind {@link #TEXT}, {@link #INTEGER}, {@link #NUMBER} or {@link #DATE}
     * @return the field
     */
    public static FieldSpec of(String name, String kind) {
        return new FieldSpec(name, kind, "");
    }
}
