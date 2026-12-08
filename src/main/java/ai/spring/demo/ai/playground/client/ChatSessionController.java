package ai.spring.demo.ai.playground.client;

import ai.spring.demo.ai.playground.persistence.ChatSessionMapper.ChatSession;
import ai.spring.demo.ai.playground.services.ChatSessionService;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/chat-sessions")
public class ChatSessionController {
    private final ChatSessionService service;
    public ChatSessionController(ChatSessionService service) {this.service=service;}
    @GetMapping public Mono<List<ChatSession>> list(Principal principal) {
        return Mono.fromCallable(() -> service.list(principal.getName())).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping public Mono<ChatSession> create(Principal principal) {
        return Mono.fromCallable(() -> service.create(principal.getName())).subscribeOn(Schedulers.boundedElastic());
    }
}
