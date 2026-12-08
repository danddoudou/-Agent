package ai.spring.demo.ai.playground.client;

import ai.spring.demo.ai.playground.services.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.BeforeEach;
import ai.spring.demo.ai.playground.services.DatabaseTestSupport;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class TicketControllerTest extends DatabaseTestSupport {
    @Test void onlyExplicitPostConfirmationCreatesAndNeverAcceptsClientBusinessFields() {
        var draft = service.prepare("U1001", "api-chat", "O1001", "RETURN", "商品未使用且包装配件完整，不想要了");
        var mapper=context.getBean(ai.spring.demo.ai.playground.persistence.ChatSessionMapper.class);
        mapper.insert("api-chat","U1001",clock.instant());
        var sessions=new ChatSessionService(mapper,clock);
        WebTestClient client = WebTestClient.bindToController(new TicketController(service,sessions))
            .webFilter((exchange,chain) -> chain.filter(exchange.mutate()
                .principal(reactor.core.publisher.Mono.just((java.security.Principal) () -> "U1001")).build())).build();
        String url = "/api/tickets/drafts/" + draft.draftId() + "/confirm";
        client.get().uri(url).exchange().expectStatus().isEqualTo(405);
        client.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("chatId", "api-chat")).exchange().expectStatus().isBadRequest();
        client.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("chatId", "other-chat", "confirmed", true)).exchange().expectStatus().isNotFound();
        client.get().uri("/api/tickets/workspace?chatId=api-chat").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.tickets.length()").isEqualTo(0);
        var request = Map.of("chatId", "api-chat", "confirmed", true, "orderId", "O2001", "problemDescription", "tampered");
        client.post().uri(url).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.orderId").isEqualTo("O1001")
                .jsonPath("$.problemDescription").isEqualTo(draft.problemDescription())
                .jsonPath("$.status").isEqualTo("PENDING_REVIEW");
        client.post().uri(url).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange().expectStatus().isOk();
        client.get().uri("/api/tickets/workspace?chatId=api-chat").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.tickets.length()").isEqualTo(1);
    }
}
