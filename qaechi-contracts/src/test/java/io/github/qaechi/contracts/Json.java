package io.github.qaechi.contracts;

import java.time.OffsetDateTime;
import java.util.Iterator;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** JSON compared by meaning: nulls dropped, timestamps as instants. */
final class Json {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Set<String> TIMES = Set.of("createdAt", "finishedAt");

    private Json() {
    }

    static JsonNode normal(String json) {
        return normal(MAPPER.readTree(json), null);
    }

    private static JsonNode normal(JsonNode node, String key) {
        if (node.isObject()) {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            for (var entry : node.properties()) {
                if (!entry.getValue().isNull()) {
                    out.set(entry.getKey(), normal(entry.getValue(), entry.getKey()));
                }
            }
            return out;
        }
        if (node.isArray()) {
            var out = JsonNodeFactory.instance.arrayNode();
            for (Iterator<JsonNode> it = node.values().iterator(); it.hasNext(); ) {
                out.add(normal(it.next(), null));
            }
            return out;
        }
        if (key != null && TIMES.contains(key) && node.isString()) {
            return JsonNodeFactory.instance.stringNode(OffsetDateTime.parse(node.stringValue()).toInstant().toString());
        }
        return node;
    }
}
