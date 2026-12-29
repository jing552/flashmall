package com.flashmall.ai.observability;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * OpenTelemetry instrumentation entry point. Exporter is intentionally not wired yet: traces
 * expose traceId/span metadata for logs and can be exported to Langfuse later by adding an OTLP
 * exporter to the SDK provider without changing business code.
 */
@Component
public class AiTracing {

    private final OpenTelemetry openTelemetry;
    private final Tracer tracer;

    public AiTracing() {
        this.openTelemetry = OpenTelemetrySdk.builder()
                .setTracerProvider(SdkTracerProvider.builder().build())
                .build();
        this.tracer = openTelemetry.getTracer("com.flashmall.ai");
    }

    public TraceHandle startTurn(String conversationNo) {
        Span span = tracer.spanBuilder("ai.chat.turn")
                .setAttribute("ai.conversation_no", conversationNo == null ? "" : conversationNo)
                .startSpan();
        return new TraceHandle(span, span.getSpanContext().getTraceId());
    }

    public Span startSpan(TraceHandle parent, String name) {
        io.opentelemetry.context.Context parentContext = io.opentelemetry.context.Context.root();
        if (parent != null && parent.span() != null) {
            parentContext = parentContext.with(parent.span());
        }
        return tracer.spanBuilder(name)
                .setParent(parentContext)
                .startSpan();
    }

    public <T> T withSpan(TraceHandle parent, String name, Supplier<T> action) {
        Span span = startSpan(parent, name);
        try (var ignored = span.makeCurrent()) {
            T result = action.get();
            span.setStatus(StatusCode.OK);
            return result;
        } catch (RuntimeException ex) {
            span.recordException(ex);
            span.setStatus(StatusCode.ERROR, ex.getClass().getSimpleName());
            throw ex;
        } finally {
            span.end();
        }
    }

    public void endTurn(TraceHandle handle, String result, Throwable error) {
        if (handle == null || handle.span() == null) {
            return;
        }
        handle.span().setAttribute("ai.result", result == null ? "" : result);
        if (error != null) {
            error(handle.span(), "TURN_FAILED", error);
        } else {
            handle.span().setStatus(StatusCode.OK);
        }
        handle.span().end();
    }

    public static void error(Span span, String category, Throwable ex) {
        if (span == null) {
            return;
        }
        span.setAttribute("error.category", category == null ? "" : category);
        if (ex != null) {
            span.recordException(ex);
        }
        span.setStatus(StatusCode.ERROR, category == null ? "ERROR" : category);
    }

    public static void end(Span span) {
        if (span != null) {
            span.end();
        }
    }

    public static String traceId(Span span) {
        if (span == null) {
            return "";
        }
        SpanContext context = span.getSpanContext();
        return context.isValid() ? context.getTraceId() : "";
    }

    public static final class TraceHandle {
        private final Span span;
        private final String traceId;

        public TraceHandle(Span span, String traceId) {
            this.span = span;
            this.traceId = traceId == null ? "" : traceId;
        }

        public Span span() {
            return span;
        }

        public String traceId() {
            return traceId;
        }
    }
}
