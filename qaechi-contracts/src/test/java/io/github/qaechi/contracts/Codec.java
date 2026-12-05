package io.github.qaechi.contracts;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes the records with one Jackson line, configured as an application would. */
interface Codec {

    String name();

    <T> T read(String json, Class<T> type) throws Exception;

    String write(Object value) throws Exception;

    /** Jackson 3 with its defaults: what Spring Boot 4 uses. */
    Codec JACKSON3 = new Codec() {
        private final JsonMapper mapper = JsonMapper.builder().build();

        @Override
        public String name() {
            return "jackson3";
        }

        @Override
        public <T> T read(String json, Class<T> type) {
            return mapper.readValue(json, type);
        }

        @Override
        public String write(Object value) {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        }

        @Override
        public String toString() {
            return name();
        }
    };

    /** Jackson 2 with jsr310, as the package documentation tells Jackson 2 users to set it up. */
    Codec JACKSON2 = new Codec() {
        private final com.fasterxml.jackson.databind.ObjectMapper mapper =
                com.fasterxml.jackson.databind.json.JsonMapper.builder()
                        .addModule(new JavaTimeModule())
                        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .build();

        @Override
        public String name() {
            return "jackson2";
        }

        @Override
        public <T> T read(String json, Class<T> type) throws Exception {
            return mapper.readValue(json, type);
        }

        @Override
        public String write(Object value) throws Exception {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        }

        @Override
        public String toString() {
            return name();
        }
    };
}
