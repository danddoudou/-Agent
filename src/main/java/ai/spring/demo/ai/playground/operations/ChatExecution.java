package ai.spring.demo.ai.playground.operations;

import ai.spring.demo.ai.playground.services.CustomerSupportAssistant;
import io.micrometer.core.instrument.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.*;
import reactor.core.scheduler.Schedulers;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;

/** Bounded waiting, explicit outcomes, no automatic replay of tool-capable requests. */
@Service
public class ChatExecution {
    private final CustomerSupportAssistant agent;
    private final MeterRegistry meters;
    private final OperationsMonitor monitor;
    private final Duration retrievalTimeout,idleTimeout,totalTimeout;
    private final AtomicInteger active=new AtomicInteger();
    public ChatExecution(CustomerSupportAssistant agent,MeterRegistry meters,OperationsMonitor monitor,
            @Value("${app.chat.retrieval-timeout:10s}") Duration retrievalTimeout,
            @Value("${app.chat.idle-timeout:30s}") Duration idleTimeout,
            @Value("${app.chat.total-timeout:90s}") Duration totalTimeout) {
        this.agent=agent;this.meters=meters;this.monitor=monitor;
        this.retrievalTimeout=positive(retrievalTimeout);this.idleTimeout=positive(idleTimeout);this.totalTimeout=positive(totalTimeout);
        Gauge.builder("after_sales.chat.active",active,AtomicInteger::get).register(meters);
    }
    private static Duration positive(Duration value) {
        if(value.isNegative() || value.isZero()) throw new IllegalArgumentException("Chat timeouts must be positive");
        return value;
    }
    public Flux<String> chat(String userId,String chatId,String question) {
        return track("chat",()-> {
            active.incrementAndGet();
            var retrieval=track("retrieval",()->Mono.fromCallable(()-> {
                    try { return new Retrieved(agent.retrieve(userId,chatId,question),null); }
                    catch(Exception error) { return new Retrieved(null,error); }
                })
                .subscribeOn(Schedulers.boundedElastic())
                // Return blocking errors as data until delivered: cancelled work cannot dump raw errors via onErrorDropped.
                .flatMap(result->result.failure()==null ? Mono.just(result.evidence()) : Mono.error(result.failure()))
                .timeout(retrievalTimeout,Mono.error(ApiErrors.timeout("RETRIEVAL"))).flux()).single();
            return retrieval.flatMapMany(evidence->track("model",()->Flux.defer(()->agent.respond(userId,chatId,question,evidence))
                .filter(text->!text.isEmpty())
                .switchIfEmpty(Flux.error(new ApiErrors.ChatFailure(new ApiErrors.Failure(502,"MODEL_EMPTY_RESPONSE","模型未返回有效内容，请核对草稿状态后重试。",true))))
                .timeout(idleTimeout,Flux.error(ApiErrors.timeout("MODEL_IDLE"))))
                .concatWithValues(evidence.footer()))
                .takeUntilOther(Mono.delay(totalTimeout).flatMap(t->Mono.error(ApiErrors.timeout("CHAT_TOTAL"))))
                .onErrorMap(e->e instanceof ApiErrors.ChatFailure ? e : new ApiErrors.ChatFailure(ApiErrors.model(e)))
                .doFinally(signal->active.decrementAndGet());
        });
    }
    private record Retrieved(ai.spring.demo.ai.playground.rag.RuleRetrievalService.Evidence evidence,Throwable failure) {}
    private <T> Flux<T> track(String stage,Supplier<Flux<T>> source) {
        return Flux.defer(()-> {
            long start=System.nanoTime();AtomicReference<String> outcome=new AtomicReference<>("cancelled");
            AtomicBoolean first=new AtomicBoolean();
            return Flux.defer(source)
                .doOnNext(value->{ if(stage.equals("model") && first.compareAndSet(false,true))
                    meters.timer("after_sales.chat.first_token").record(System.nanoTime()-start,TimeUnit.NANOSECONDS); })
                .doOnComplete(()->outcome.set("success"))
                .doOnError(e->outcome.set(ApiErrors.model(e).code().endsWith("TIMEOUT") ? "timeout" : "error"))
                .doFinally(signal->{
                    String result=outcome.get();
                    meters.timer("after_sales.ai.duration","stage",stage,"outcome",result).record(System.nanoTime()-start,TimeUnit.NANOSECONDS);
                    if(stage.equals("chat")) monitor.record(result);
                });
        });
    }
}
