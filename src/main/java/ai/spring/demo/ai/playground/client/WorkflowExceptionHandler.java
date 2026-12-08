package ai.spring.demo.ai.playground.client;
import ai.spring.demo.ai.playground.services.TicketWorkflowService.WorkflowException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
@RestControllerAdvice
public class WorkflowExceptionHandler {
    @ExceptionHandler(WorkflowException.class)
    public ResponseEntity<ai.spring.demo.ai.playground.operations.ApiErrors.Body> handle(WorkflowException error,org.springframework.web.server.ServerWebExchange exchange){
        return ResponseEntity.status(error.status).body(ai.spring.demo.ai.playground.operations.ApiErrors.classify(error)
            .body(ai.spring.demo.ai.playground.operations.RequestTrace.id(exchange)));
    }
    public record ErrorBody(String code,String message){}
}
