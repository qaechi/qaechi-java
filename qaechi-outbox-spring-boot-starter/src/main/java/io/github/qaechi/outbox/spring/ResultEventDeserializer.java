package io.github.qaechi.outbox.spring;

import io.github.qaechi.contracts.ResultEvent;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.Deserializer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Reads {@link ResultEvent}s from Kafka record values (JSON, contract v1). */
public class ResultEventDeserializer implements Deserializer<ResultEvent> {

    private final JsonMapper json = JsonMapper.builder().build();

    /** A deserializer with its own Jackson 3 mapper. */
    public ResultEventDeserializer() {
    }

    @Override
    public ResultEvent deserialize(String topic, byte[] data) {
        if (data == null) {
            return null;
        }
        try {
            return json.readValue(data, ResultEvent.class);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new SerializationException("not a qaechi result event on " + topic + ": " + e.getMessage(), e);
        }
    }
}
