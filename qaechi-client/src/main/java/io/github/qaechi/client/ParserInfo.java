package io.github.qaechi.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * A parser plugin, as {@code GET /parsers} lists it.
 *
 * @param name        plugin name
 * @param version     plugin version
 * @param docTypes    document types it reads
 * @param extensions  file extensions it reads
 * @param sourceKinds source kinds it reads
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ParserInfo(String name, String version, List<String> docTypes, List<String> extensions,
                         List<String> sourceKinds) {

    /** Fills in empty lists. */
    public ParserInfo {
        docTypes = docTypes == null ? List.of() : List.copyOf(docTypes);
        extensions = extensions == null ? List.of() : List.copyOf(extensions);
        sourceKinds = sourceKinds == null ? List.of() : List.copyOf(sourceKinds);
    }
}
