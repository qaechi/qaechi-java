package io.github.qaechi.contracts;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the parser's security checks found in one document: page numbers and counts, never text.
 * Since 1.3 (contract 1.4).
 *
 * @param hiddenTextPages pages with text no reader sees, left out of what the model read
 * @param instructionPages pages with visible lines that address the model
 * @param maskedForModel  ID numbers replaced before a model call, by kind ({@code rrn}, {@code brn}, ...)
 * @param maskedInOutput  ID numbers covered in the stored result, by kind
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record SecurityReport(List<Integer> hiddenTextPages, List<Integer> instructionPages,
                             Map<String, Integer> maskedForModel, Map<String, Integer> maskedInOutput) {

    /** Fills in empty lists and maps. */
    public SecurityReport {
        hiddenTextPages = hiddenTextPages == null ? List.of() : List.copyOf(hiddenTextPages);
        instructionPages = instructionPages == null ? List.of() : List.copyOf(instructionPages);
        maskedForModel = copy(maskedForModel);
        maskedInOutput = copy(maskedInOutput);
    }

    private static Map<String, Integer> copy(Map<String, Integer> counts) {
        return counts == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }

    /**
     * Whether the checks found anything: hidden text, instruction-like lines or ID numbers.
     *
     * @return true when any list or map is not empty
     */
    @JsonIgnore
    public boolean found() {
        return !hiddenTextPages.isEmpty() || !instructionPages.isEmpty() || !maskedForModel.isEmpty()
                || !maskedInOutput.isEmpty();
    }
}
