package ai.spring.demo.ai.playground.client;
import ai.spring.demo.ai.playground.data.TicketWorkflowModels.Detail;
import ai.spring.demo.ai.playground.services.TicketWorkflowService;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
@RestController
public class TicketDetailController {
    private final TicketWorkflowService service;
    public TicketDetailController(TicketWorkflowService service){this.service=service;}
    @GetMapping("/api/tickets/{ticketId}")
    public Mono<Detail> detail(@PathVariable String ticketId,Principal principal) {
        return Mono.fromCallable(()->service.ownDetail(principal.getName(),ticketId)).subscribeOn(Schedulers.boundedElastic());
    }
}
