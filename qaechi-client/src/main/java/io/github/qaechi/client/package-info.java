/**
 * A client for the qaechi-parser HTTP API.
 *
 * <pre>{@code
 * QaechiClient qaechi = QaechiClient.builder(URI.create("http://127.0.0.1:3100"))
 *         .token(System.getenv("QAECHI_INTERNAL_TOKEN"))
 *         .build();
 * Extraction result = qaechi.extract(JobRequest.builder("inv-42", "2026/11/inv-42.pdf", "invoice")
 *         .field("vendor", FieldSpec.TEXT)
 *         .field("amount", FieldSpec.NUMBER)
 *         .build());
 * }</pre>
 *
 * <p>The client is immutable and thread-safe: build one and share it. It uses the JDK
 * {@link java.net.http.HttpClient} on HTTP/1.1 and its own Jackson 3 mapper, so the JSON settings
 * of your application never change what is sent to the parser.
 */
package io.github.qaechi.client;
