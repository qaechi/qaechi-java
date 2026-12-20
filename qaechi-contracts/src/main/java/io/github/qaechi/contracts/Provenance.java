package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/**
 * Where a value came from. {@code quote} is cut from the source as is.
 *
 * @param documentId the document
 * @param chunkId    the chunk the quote is in, when known
 * @param page       the page, when the format has pages
 * @param quote      the text the value was read from
 * @param locator    where the section starts in a document without fixed pages, such as an HTML
 *                   {@code #anchor} or CSS path; at most 500 characters. Since 1.1 (contract 1.2)
 * @param ocr        true when the page was read by OCR (a scanned PDF page or an image). The
 *                   quote then matches the OCR text, which can differ from the paper, so send
 *                   the value for review. False when absent or null (JSON from a parser
 *                   before contract 1.3). Since 1.2 (contract 1.3)
 * @param masked     true when ID numbers in the quote, or in the value of a sensitive field,
 *                   were covered before the result was stored ({@code 900101-1******}). The quote
 *                   check ran on the full quote first. False when absent. Since 1.3 (contract 1.4)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record Provenance(String documentId, Integer chunkId, Integer page, String quote, String locator,
                         @JsonSetter(nulls = Nulls.AS_EMPTY) boolean ocr,
                         @JsonSetter(nulls = Nulls.AS_EMPTY) boolean masked) {

    /** Checks the required parts. */
    public Provenance {
        Checks.notNull("documentId", documentId);
        Checks.notNull("quote", quote);
        Checks.max("locator", locator, 500);
    }

    /**
     * Provenance with a quote as read, as before contract 1.4.
     *
     * @param documentId the document
     * @param chunkId    the chunk the quote is in, when known
     * @param page       the page, when the format has pages
     * @param quote      the text the value was read from
     * @param locator    where the section starts in a document without fixed pages
     * @param ocr        true when the page was read by OCR
     */
    public Provenance(String documentId, Integer chunkId, Integer page, String quote, String locator,
                      boolean ocr) {
        this(documentId, chunkId, page, quote, locator, ocr, false);
    }

    /**
     * Provenance of a page that was not read by OCR, as before contract 1.3.
     *
     * @param documentId the document
     * @param chunkId    the chunk the quote is in, when known
     * @param page       the page, when the format has pages
     * @param quote      the text the value was read from
     * @param locator    where the section starts in a document without fixed pages
     */
    public Provenance(String documentId, Integer chunkId, Integer page, String quote, String locator) {
        this(documentId, chunkId, page, quote, locator, false, false);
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
        this(documentId, chunkId, page, quote, null, false, false);
    }
}
