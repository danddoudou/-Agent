package ai.spring.demo.ai.playground.client;
import ai.spring.demo.ai.playground.persistence.SupportMapper;
import ai.spring.demo.ai.playground.services.TicketWorkflowService;
import ai.spring.demo.ai.playground.data.TicketWorkflowModels.*;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.util.List;
import java.security.Principal;
@RestController
@RequestMapping("/api/support")
public class SupportController {
    private final SupportMapper mapper;
    private final TicketWorkflowService workflow;
    public SupportController(SupportMapper mapper,TicketWorkflowService workflow) {this.mapper=mapper;this.workflow=workflow;}
    @GetMapping("/tickets")
    public Mono<List<SupportMapper.SupportTicket>> tickets() {
        return Mono.fromCallable(mapper::recentTickets).subscribeOn(Schedulers.boundedElastic());
    }
    @GetMapping("/tickets/{ticketId}")
    public Mono<Detail> detail(@PathVariable String ticketId,Principal principal) {
        return Mono.fromCallable(()->workflow.supportDetail(principal.getName(),ticketId)).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping("/tickets/{ticketId}/actions")
    public Mono<Detail> transition(@PathVariable String ticketId,@RequestBody TransitionRequest request,Principal principal) {
        return Mono.fromCallable(()->workflow.transition(principal.getName(),ticketId,request)).subscribeOn(Schedulers.boundedElastic());
    }
}
