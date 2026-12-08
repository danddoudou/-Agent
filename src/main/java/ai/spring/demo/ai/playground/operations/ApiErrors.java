package ai.spring.demo.ai.playground.operations;

import ai.spring.demo.ai.playground.services.TicketService.TicketException;
import ai.spring.demo.ai.playground.services.TicketWorkflowService.WorkflowException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.web.server.*;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.client.RestClientResponseException;
import reactor.core.publisher.Mono;
import java.util.*;
import java.util.concurrent.TimeoutException;

/** Only server-authored messages cross the boundary. Never serialize exception bodies. */
public final class ApiErrors {
    private static final ObjectMapper JSON=new ObjectMapper();
    public record Body(String code,String message,String traceId,boolean retryable) {}
    public record Failure(int status,String code,String message,boolean retryable) {
        public Body body(String traceId) { return new Body(code,message,traceId,retryable); }
    }
    public static final class ChatFailure extends RuntimeException {
        public final Failure failure;
        public ChatFailure(Failure failure) { super(failure.code()); this.failure=failure; }
    }
    public static ChatFailure timeout(String stage) {
        return new ChatFailure(new Failure(504,stage+"_TIMEOUT","回复等待超时，已有内容可能不完整。请先核对草稿或工单状态，再决定是否重试。",true));
    }
    public static Failure classify(Throwable error) {
        Set<Throwable> visited=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Throwable e=error;e!=null && visited.add(e);e=e.getCause()) {
            if(e instanceof ChatFailure f) return f.failure;
            if(e instanceof TicketException f) return new Failure(f.status(),f.code(),f.getMessage(),false);
            if(e instanceof WorkflowException f) return new Failure(f.status,f.code,f.getMessage(),false);
            if(e instanceof DataAccessException) return new Failure(503,"DATABASE_UNAVAILABLE","数据服务暂不可用。请稍后刷新并核对操作结果，不要连续重复提交。",false);
            if(e instanceof TimeoutException) return timeout("CHAT").failure;
            if(e instanceof ResponseStatusException f) return http(f.getStatusCode().value());
        }
        return new Failure(500,"INTERNAL_ERROR","服务暂时无法完成请求，请凭查询编号联系维护人员。",false);
    }
    public static Failure model(Throwable error) {
        Failure known=classify(error);
        if(!known.code().equals("INTERNAL_ERROR")) return known;
        Set<Throwable> visited=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Throwable e=error;e!=null && visited.add(e);e=e.getCause()) {
            int status=e instanceof WebClientResponseException w ? w.getStatusCode().value()
                : e instanceof RestClientResponseException r ? r.getStatusCode().value() : 0;
            if(status>0) return provider(status);
        }
        return new Failure(502,"MODEL_UNAVAILABLE","模型或检索服务暂不可用，未完成的回答不能作为办理结果。请先核对草稿状态。",true);
    }
    public static Failure provider(int status) {
        if(status==429) return new Failure(503,"MODEL_RATE_LIMITED","模型服务限流或额度不足，请检查额度后稍后重试。",true);
        if(status==401 || status==403) return new Failure(503,"MODEL_CONFIGURATION_ERROR","模型服务鉴权失败，请联系维护人员检查配置。",false);
        return new Failure(502,"MODEL_UNAVAILABLE","模型服务暂不可用，未完成的回答不能作为办理结果。请先核对草稿状态。",true);
    }
    public static Failure http(int status) {
        return switch(status) {
            case 400,413,415,422 -> new Failure(status,"INVALID_REQUEST","请求格式或参数不正确，请检查后重试。",false);
            case 401 -> new Failure(401,"UNAUTHENTICATED","请先登录",false);
            case 403 -> new Failure(403,"FORBIDDEN","无权执行此操作或安全令牌已失效，请刷新后重试。",false);
            case 404 -> new Failure(404,"NOT_FOUND","未找到可访问的资源",false);
            case 405 -> new Failure(405,"METHOD_NOT_ALLOWED","请求方法不受支持",false);
            default -> new Failure(status>=400 && status<600 ? status : 500,"REQUEST_FAILED","请求未完成，请凭查询编号联系维护人员。",false);
        };
    }
    public static Mono<Void> write(ServerWebExchange exchange,Failure failure) {
        if(exchange.getResponse().isCommitted()) return Mono.empty();
        exchange.getResponse().setStatusCode(HttpStatusCode.valueOf(failure.status()));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().setCacheControl("no-store");
        try {
            byte[] bytes=JSON.writeValueAsBytes(failure.body(RequestTrace.id(exchange)));
            return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
        } catch(Exception e) { return Mono.error(e); }
    }
    private ApiErrors() {}
}
