package ai.spring.demo.ai.playground.operations;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class OperationsMonitorTest {
    static class TestClock extends Clock {
        Instant now=Instant.parse("2026-11-30T00:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return now;}
    }
    @Test void rollingBucketsTriggerAndRecoverWithoutCountingCancellation() {
        var clock=new TestClock();var monitor=new OperationsMonitor(new SimpleMeterRegistry(),clock);
        monitor.record("cancelled");monitor.record("error");
        assertTrue(monitor.snapshot().alerts().isEmpty());
        for(int i=0;i<4;i++)monitor.record("success");
        assertEquals("CHAT_ERROR_RATE",monitor.snapshot().alerts().get(0).code());
        for(int i=0;i<3;i++)monitor.record("timeout");
        assertEquals(2,monitor.snapshot().alerts().size());
        assertEquals(3,monitor.snapshot().windowTimeouts());
        monitor.evaluateAlerts();clock.now=clock.now.plusSeconds(301);monitor.evaluateAlerts();
        assertEquals(0,monitor.snapshot().windowCompleted());assertTrue(monitor.snapshot().alerts().isEmpty());
    }
    @Test void rawExceptionDetailsNeverEnterPublicError() {
        var failure=ApiErrors.classify(new org.springframework.dao.DataAccessResourceFailureException("password=secret SQL select..."));
        assertEquals("DATABASE_UNAVAILABLE",failure.code());assertFalse(failure.message().contains("secret"));assertFalse(failure.retryable());
        var unknown=ApiErrors.classify(new IllegalStateException("sk-secret"));assertEquals(500,unknown.status());assertFalse(unknown.message().contains("sk-secret"));
    }
    @Test void poolPressureRequiresBothUtilizationAndWaiting() {
        var registry=new SimpleMeterRegistry();var clock=new TestClock();var monitor=new OperationsMonitor(registry,clock);
        registry.gauge("hikaricp.connections.active",8);registry.gauge("hikaricp.connections.max",10);
        var waiting=new java.util.concurrent.atomic.AtomicInteger();registry.gauge("hikaricp.connections.pending",waiting);
        assertTrue(monitor.snapshot().alerts().isEmpty());waiting.set(1);
        assertEquals("DATABASE_POOL_PRESSURE",monitor.snapshot().alerts().get(0).code());
    }
}
