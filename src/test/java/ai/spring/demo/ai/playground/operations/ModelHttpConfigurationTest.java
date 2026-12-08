package ai.spring.demo.ai.playground.operations;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;
import static org.junit.jupiter.api.Assertions.*;

class ModelHttpConfigurationTest {
    HttpServer server;String url;AtomicInteger requests;
    @BeforeEach void setup() throws Exception {
        requests=new AtomicInteger();server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{
            requests.incrementAndGet();byte[] body="upstream-private-error-body".getBytes();
            exchange.sendResponseHeaders(429,body.length);exchange.getResponseBody().write(body);exchange.close();
        });server.start();url="http://127.0.0.1:"+server.getAddress().getPort();
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void blockingProviderStatusIsTypedBeforeItsBodyCanLeak() {
        var builder=RestClient.builder();new ModelHttpConfiguration().modelRestClient(Duration.ofSeconds(1),Duration.ofSeconds(1)).customize(builder);
        var error=assertThrows(ApiErrors.ChatFailure.class,()->builder.build().get().uri(url).retrieve().body(String.class));
        assertEquals("MODEL_RATE_LIMITED",error.failure.code());assertFalse(error.toString().contains("private"));assertEquals(1,requests.get());
    }
    @Test void streamingProviderStatusIsTypedAndBodyReleasedWithoutRetry() {
        var builder=WebClient.builder();new ModelHttpConfiguration().modelWebClient(Duration.ofSeconds(1),Duration.ofSeconds(1)).customize(builder);
        StepVerifier.create(builder.build().get().uri(url).retrieve().bodyToFlux(String.class))
            .expectErrorMatches(e->e instanceof ApiErrors.ChatFailure && ApiErrors.model(e).code().equals("MODEL_RATE_LIMITED") && !e.toString().contains("private"))
            .verify(Duration.ofSeconds(5));
        assertEquals(1,requests.get());
    }
}
