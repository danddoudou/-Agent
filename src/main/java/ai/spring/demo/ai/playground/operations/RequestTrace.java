package ai.spring.demo.ai.playground.operations;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;
import java.util.UUID;

@Component @Order(-200)
public class RequestTrace implements WebFilter {
    private static final String KEY=RequestTrace.class.getName();
    public static String id(ServerWebExchange exchange) {
        return (String)exchange.getAttributes().computeIfAbsent(KEY,k->UUID.randomUUID().toString());
    }
    @Override public Mono<Void> filter(ServerWebExchange exchange,WebFilterChain chain) {
        // Ignore client-supplied identifiers: neither log injection nor unbounded metric tags.
        exchange.getResponse().getHeaders().set("X-Request-Id",id(exchange));
        return chain.filter(exchange);
    }
}
