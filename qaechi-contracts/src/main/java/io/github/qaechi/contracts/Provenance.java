package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Where a value came from. {@code quote} is cut from the source as is.
 *
 * @param documentId the document
 * @param chunkId    the chunk the quote is in, when known
 * @param page       the page, when the format has pages
 * @param quote      the text the value was read from
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Provenance(String documentId, Integer chunkId, Integer page, String quote) {

    /** Checks the required parts. */
    public Provenance {
        Checks.notNull("documentId", documentId);
        Checks.notNull("quote", quote);
    }
}
