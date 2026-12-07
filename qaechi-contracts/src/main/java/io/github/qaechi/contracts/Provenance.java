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
 * @param locator    where the section starts in a document without fixed pages, such as an HTML
 *                   {@code #anchor} or CSS path; at most 500 characters. Since 1.1 (contract 1.2)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Provenance(String documentId, Integer chunkId, Integer page, String quote, String locator) {

    /** Checks the required parts. */
    public Provenance {
        Checks.notNull("documentId", documentId);
        Checks.notNull("quote", quote);
        Checks.max("locator", locator, 500);
    }

    /**
     * Provenance without a locator, as before contract 1.2.
     *
     * @param documentId the document
     * @param chunkId    the chunk the quote is in, when known
     * @param page       the page, when the format has pages
     * @param quote      the text the value was read from
     */
    public Provenance(String documentId, Integer chunkId, Integer page, String quote) {
        this(documentId, chunkId, page, quote, null);
    }
}
