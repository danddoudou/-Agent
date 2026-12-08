package ai.spring.demo.ai.playground.operations;

import ai.spring.demo.ai.playground.services.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;

/** Outer to transactions: includes commit failures; only finite code-defined method tags. */
@Aspect @Component @Order(0)
public class BusinessMetrics {
    private final MeterRegistry meters;
    public BusinessMetrics(MeterRegistry meters) {this.meters=meters;}
    @Around("execution(public * ai.spring.demo.ai.playground.services.OrderTools.*(..)) || execution(public * ai.spring.demo.ai.playground.services.TicketTools.*(..)) || execution(public * ai.spring.demo.ai.playground.services.TicketService.*(..)) || execution(public * ai.spring.demo.ai.playground.services.TicketWorkflowService.*(..))")
    public Object measure(ProceedingJoinPoint call) throws Throwable {
        long start=System.nanoTime();String result="success";
        try {
            Object value=call.proceed();
            String code=value instanceof OrderTools.OrderQueryResult r ? r.code()
                : value instanceof TicketTools.DraftResult r ? r.code() : value instanceof TicketTools.WorkspaceResult r ? r.code() : "SUCCESS";
            if(!code.equals("SUCCESS") && !code.equals("DRAFT_READY")) result="rejected";
            return value;
        } catch(Throwable error) {
            var failure=ApiErrors.classify(error);int status=failure.status();result=status==409 ? "conflict" : status<500 ? "rejected" : "error";
            // Sanitize before Spring AI wraps tool exceptions or aggregates model messages.
            if(status>=500 && (call.getTarget() instanceof OrderTools || call.getTarget() instanceof TicketTools))
                throw new ApiErrors.ChatFailure(failure);
            throw error;
        } finally {
            meters.timer("after_sales.business.duration","operation",call.getSignature().getDeclaringType().getSimpleName()+"."+call.getSignature().getName(),"outcome",result)
                .record(System.nanoTime()-start,TimeUnit.NANOSECONDS);
        }
    }
}
