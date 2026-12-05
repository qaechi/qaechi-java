package io.github.qaechi.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * One page of {@code GET /results}, newest first.
 *
 * @param items  the results on this page
 * @param total  results in all pages
 * @param limit  the page size asked for
 * @param offset where this page starts
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ResultPage(List<ExtractionSummary> items, int total, int limit, int offset) {

    /** Fills in an empty list. */
    public ResultPage {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * Whether there are results after this page.
     *
     * @return offset + items &lt; total
     */
    public boolean hasMore() {
        return offset + items.size() < total;
    }
}
