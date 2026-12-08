package ai.spring.demo.ai.playground.operations;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.web.server.ServerWebExchange;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Mono;

/** Covers malformed JSON, route errors, business failures and unexpected failures before commit. */
@Component @Order(-2)
public class ApiExceptionHandler implements ErrorWebExceptionHandler {
    private final MeterRegistry meters;
    public ApiExceptionHandler(MeterRegistry meters) { this.meters=meters; }
    @Override public Mono<Void> handle(ServerWebExchange exchange,Throwable error) {
        if(exchange.getResponse().isCommitted()) return Mono.error(error);
        var failure=ApiErrors.classify(error);
        meters.counter("after_sales.http.errors","status",Integer.toString(failure.status())).increment();
        LoggerFactory.getLogger(getClass()).warn("request_failed traceId={} code={} exceptionType={}",
            RequestTrace.id(exchange),failure.code(),error.getClass().getSimpleName());
        return ApiErrors.write(exchange,failure);
    }
}
