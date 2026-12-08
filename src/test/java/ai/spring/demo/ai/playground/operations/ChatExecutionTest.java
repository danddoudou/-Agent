package ai.spring.demo.ai.playground.operations;

import ai.spring.demo.ai.playground.services.CustomerSupportAssistant;
import ai.spring.demo.ai.playground.rag.RuleRetrievalService.Evidence;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import reactor.core.publisher.*;
import reactor.test.StepVerifier;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.awaitility.Awaitility.await;

class ChatExecutionTest {
    CustomerSupportAssistant agent;
    SimpleMeterRegistry meters;
    OperationsMonitor monitor;
    Evidence evidence=new Evidence("question",List.of());
    @BeforeEach void setup() {
        agent=mock(CustomerSupportAssistant.class);meters=new SimpleMeterRegistry();monitor=new OperationsMonitor(meters);
        when(agent.retrieve("user","chat","question")).thenReturn(evidence);
    }
    @AfterEach void close(){meters.close();}
    ChatExecution execution(long retrieval,long idle,long total) {return new ChatExecution(agent,meters,monitor,Duration.ofMillis(retrieval),Duration.ofMillis(idle),Duration.ofMillis(total));}
    void outcome(String expected) {
        await().atMost(Duration.ofSeconds(2)).untilAsserted(()-> {
            assertEquals(1,meters.get("after_sales.ai.duration").tags("stage","chat","outcome",expected).timer().count());
            assertEquals(0,meters.get("after_sales.chat.active").gauge().value());
        });
    }
    @Test void successRecordsStagesAndFirstChunkWithoutIdentifiers() {
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.just("你好"));
        StepVerifier.create(execution(2000,2000,5000).chat("user","chat","question")).expectNext("你好","").verifyComplete();
        outcome("success");assertEquals(1,meters.get("after_sales.chat.first_token").timer().count());
        assertTrue(meters.getMeters().stream().flatMap(m->m.getId().getTags().stream()).noneMatch(t->List.of("userId","chatId","question","orderId","traceId").contains(t.getKey())));
    }
    @Test void idleTimeoutAfterPartialOutputCancelsModelAndDoesNotRetry() {
        AtomicBoolean cancelled=new AtomicBoolean();
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.concat(Flux.just("部分内容"),Flux.<String>never()).doOnCancel(()->cancelled.set(true)));
        StepVerifier.create(execution(2000,50,5000).chat("user","chat","question")).expectNext("部分内容")
            .expectErrorMatches(e->ApiErrors.classify(e).code().equals("MODEL_IDLE_TIMEOUT")).verify(Duration.ofSeconds(3));
        outcome("timeout");assertTrue(cancelled.get());verify(agent,times(1)).respond(anyString(),anyString(),anyString(),any());
    }
    @Test void totalDeadlineStopsContinuouslyEmittingModel() {
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.interval(Duration.ofMillis(10)).map(i->"a"));
        StepVerifier.create(execution(2000,1000,150).chat("user","chat","question"))
            .thenConsumeWhile(s->s.equals("a"))
            .expectErrorMatches(e->ApiErrors.classify(e).code().equals("CHAT_TOTAL_TIMEOUT")).verify(Duration.ofSeconds(3));
        outcome("timeout");
    }
    @Test void retrievalTimeoutNeverInvokesModel() {
        when(agent.retrieve("user","chat","question")).thenAnswer(invocation->{Thread.sleep(1000);return evidence;});
        StepVerifier.create(execution(30,2000,5000).chat("user","chat","question"))
            .expectErrorMatches(e->ApiErrors.classify(e).code().equals("RETRIEVAL_TIMEOUT")).verify(Duration.ofSeconds(3));
        outcome("timeout");verify(agent,never()).respond(anyString(),anyString(),anyString(),any());
    }
    @Test void clientCancellationIsNotAFailureAndReleasesActiveGauge() {
        AtomicBoolean cancelled=new AtomicBoolean();
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.concat(Flux.just("a"),Flux.<String>never()).doOnCancel(()->cancelled.set(true)));
        StepVerifier.create(execution(2000,2000,5000).chat("user","chat","question")).expectNext("a").thenCancel().verify();
        outcome("cancelled");assertTrue(cancelled.get());assertEquals(0,monitor.snapshot().windowCompleted());
    }
    @Test void providerFailureIsSanitizedAndNotAutomaticallyReplayed() {
        var failure=org.springframework.web.reactive.function.client.WebClientResponseException.create(429,"secret-quota",org.springframework.http.HttpHeaders.EMPTY,"sk-sensitive".getBytes(),null);
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.error(failure));
        StepVerifier.create(execution(2000,2000,5000).chat("user","chat","question"))
            .expectErrorMatches(e->ApiErrors.classify(e).code().equals("MODEL_RATE_LIMITED") && !e.getMessage().contains("sensitive")).verify();
        outcome("error");verify(agent,times(1)).respond(anyString(),anyString(),anyString(),any());
    }
    @Test void emptyModelStreamIsAFailureRatherThanSuccessfulFooter() {
        when(agent.respond("user","chat","question",evidence)).thenReturn(Flux.empty());
        StepVerifier.create(execution(2000,2000,5000).chat("user","chat","question"))
            .expectErrorMatches(e->ApiErrors.classify(e).code().equals("MODEL_EMPTY_RESPONSE")).verify();
        outcome("error");
    }
}
