package ai.spring.demo.ai.playground.client;

import ai.spring.demo.ai.playground.persistence.AccountMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.security.web.server.csrf.CsrfToken;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AccountMapper mapper;
    public AuthController(AccountMapper mapper) {this.mapper=mapper;}
    @GetMapping("/csrf")
    public Mono<CsrfResponse> csrf(ServerWebExchange exchange) {
        Mono<CsrfToken> token=exchange.getAttribute(CsrfToken.class.getName());
        return token.map(value -> new CsrfResponse(value.getHeaderName(),value.getToken()));
    }
    @GetMapping("/me")
    public Mono<CurrentUser> me(Principal principal) {
        return Mono.fromCallable(() -> {
            var account=mapper.findById(principal.getName());
            return new CurrentUser(account.userId(),account.username(),account.displayName(),account.role());
        }).subscribeOn(Schedulers.boundedElastic());
    }
    public record CsrfResponse(String headerName,String token) {}
    public record CurrentUser(String userId,String username,String displayName,String role) {}
}
