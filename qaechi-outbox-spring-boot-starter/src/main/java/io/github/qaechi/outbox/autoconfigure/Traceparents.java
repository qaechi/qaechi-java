package io.github.qaechi.outbox.autoconfigure;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.util.function.Supplier;

/** The W3C traceparent of Micrometer Tracing's current span. */
final class Traceparents {

    private Traceparents() {
    }

    static Supplier<String> of(Tracer tracer) {
        return () -> {
            Span span = tracer.currentSpan();
            return span == null ? null : format(span.context());
        };
    }

    static String format(TraceContext context) {
        String traceId = context.traceId();
        String spanId = context.spanId();
        if (traceId == null || spanId == null || traceId.isEmpty() || spanId.isEmpty()) {
            return null;
        }
        // 64-bit trace IDs (older Brave setups) are padded to 128 bits, as W3C asks.
        String trace = traceId.length() < 32 ? "0".repeat(32 - traceId.length()) + traceId : traceId;
        return "00-" + trace + "-" + spanId + "-" + (Boolean.TRUE.equals(context.sampled()) ? "01" : "00");
    }
}
