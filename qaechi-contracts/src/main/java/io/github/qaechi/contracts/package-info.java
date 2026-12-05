/**
 * The qaechi wire contract, version 1, as Java records.
 *
 * <p>JSON on the wire is camelCase, the same names as the record components. Every Kafka message
 * carries {@code specVersion}; a reader accepts the major versions it knows and rejects the rest.
 * Within a major version new optional fields may be added, so every record ignores fields it does
 * not know. The JSON Schemas of v1 are published with the Python package {@code qaechi-contracts}
 * and on <a href="https://qaechi.github.io/schemas/v1/">qaechi.github.io/schemas/v1</a>; this
 * module is tested against them.
 *
 * <p>The records carry Jackson annotations only ({@code jackson-annotations} 2.x, which Jackson 3
 * uses as well), so they work with either Jackson line. With Jackson 2, register
 * {@code jackson-datatype-jsr310} for the timestamps (Spring Boot does this for you).
 *
 * <p>Requests validate themselves when built, with the limits of the JSON Schema, so a request
 * that compiles and constructs is one the parser accepts.
 */
package io.github.qaechi.contracts;
