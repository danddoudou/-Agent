package ai.spring.demo.ai.playground.operations;

import io.micrometer.core.instrument.*;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.*;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Five one-minute buckets: bounded memory, no user identifiers or message contents. */
@Component @EnableScheduling
public class OperationsMonitor {
    private final MeterRegistry registry;
    private final Clock clock;
    private final long[] minute=new long[5],completed=new long[5],failed=new long[5],timeouts=new long[5];
    private Set<String> previous=Set.of();
    @org.springframework.beans.factory.annotation.Autowired
    public OperationsMonitor(MeterRegistry registry) { this(registry,Clock.systemUTC()); }
    OperationsMonitor(MeterRegistry registry,Clock clock) { this.registry=registry;this.clock=clock;Arrays.fill(minute,-1); }
    public synchronized void record(String outcome) {
        if(outcome.equals("cancelled")) return;
        long now=clock.millis()/60000;int slot=(int)(now%5);
        if(minute[slot]!=now) {minute[slot]=now;completed[slot]=failed[slot]=timeouts[slot]=0;}
        completed[slot]++;
        if(!outcome.equals("success")) failed[slot]++;
        if(outcome.equals("timeout")) timeouts[slot]++;
    }
    public record Alert(String code,String message) {}
    public record Snapshot(long windowCompleted,long windowFailed,long windowTimeouts,double errorRate,
            double activeChats,double meanChatMs,double firstTokenMs,double databaseActive,double databaseMax,
            double databasePending,double heapUsedBytes,List<Alert> alerts,String sampledAt) {}
    public synchronized Snapshot snapshot() {
        long now=clock.millis()/60000,total=0,errors=0,slow=0;
        for(int i=0;i<5;i++) if(minute[i]>now-5 && minute[i]<=now) {total+=completed[i];errors+=failed[i];slow+=timeouts[i];}
        double ratio=total==0 ? 0 : (double)errors/total;
        double dbActive=gauge("hikaricp.connections.active"),dbMax=gauge("hikaricp.connections.max"),pending=gauge("hikaricp.connections.pending");
        List<Alert> alerts=new ArrayList<>();
        if(total>=5 && ratio>=0.2) alerts.add(new Alert("CHAT_ERROR_RATE","近五个分钟桶内聊天失败率达到 20%，且已完成请求不少于 5 次。"));
        if(slow>=3) alerts.add(new Alert("CHAT_TIMEOUTS","近五个分钟桶内聊天超时达到 3 次。"));
        if(dbMax>0 && dbActive/dbMax>=0.8 && pending>0) alerts.add(new Alert("DATABASE_POOL_PRESSURE","数据库连接池使用达到 80% 且存在等待请求。"));
        double heap=registry.find("jvm.memory.used").tag("area","heap").gauges().stream().mapToDouble(Gauge::value).filter(Double::isFinite).sum();
        return new Snapshot(total,errors,slow,ratio,gauge("after_sales.chat.active"),mean("after_sales.ai.duration","stage","chat"),
            mean("after_sales.chat.first_token",null,null),dbActive,dbMax,pending,heap,List.copyOf(alerts),Instant.now(clock).toString());
    }
    private double gauge(String name) {return registry.find(name).gauges().stream().mapToDouble(Gauge::value).filter(Double::isFinite).sum();}
    private double mean(String name,String key,String value) {
        var search=registry.find(name);if(key!=null) search.tag(key,value);
        long count=0;double total=0;
        for(var timer:search.timers()) {count+=timer.count();total+=timer.totalTime(TimeUnit.MILLISECONDS);}
        return count==0 ? 0 : total/count;
    }
    @Scheduled(fixedDelayString="${app.operations.alert-check-ms:30000}")
    public synchronized void evaluateAlerts() {
        Set<String> current=new HashSet<>();snapshot().alerts().forEach(alert->current.add(alert.code()));
        for(String code:current) if(!previous.contains(code)) LoggerFactory.getLogger(getClass()).warn("operations_alert state=OPEN code={}",code);
        for(String code:previous) if(!current.contains(code)) LoggerFactory.getLogger(getClass()).info("operations_alert state=RESOLVED code={}",code);
        previous=Set.copyOf(current);
    }
}
