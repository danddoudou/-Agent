/*
 * Copyright 2024-2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package ai.spring.demo.ai.playground.client;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ai.spring.demo.ai.playground.data.TicketModels.*;
import ai.spring.demo.ai.playground.services.ChatSessionService;
import java.security.Principal;
import ai.spring.demo.ai.playground.services.TicketService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 用户主动确认的入口；此控制器不注册为模型工具。身份取自登录 Session，会话和数据归属都由服务端检查。 */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {
    private final TicketService service;
    private final ChatSessionService sessions;
    public TicketController(TicketService service, ChatSessionService sessions) { this.service = service; this.sessions = sessions; }

    @GetMapping("/workspace")
    public Mono<Workspace> workspace(@RequestParam String chatId, Principal principal) {
        return Mono.fromCallable(() -> { sessions.requireOwned(principal.getName(), chatId); return service.workspace(principal.getName(), chatId); }).subscribeOn(Schedulers.boundedElastic());
    }

    @PostMapping("/drafts/{draftId}/confirm")
    public Mono<Ticket> confirm(@PathVariable String draftId, @RequestBody ConfirmRequest request, Principal principal) {
        return Mono.fromCallable(() -> { sessions.requireOwned(principal.getName(), request.chatId()); return service.confirm(principal.getName(), request.chatId(), draftId, Boolean.TRUE.equals(request.confirmed())); }).subscribeOn(Schedulers.boundedElastic());
    }

    @PostMapping("/drafts/{draftId}/cancel")
    public Mono<Draft> cancel(@PathVariable String draftId, @RequestBody ChatRequest request, Principal principal) {
        return Mono.fromCallable(() -> { sessions.requireOwned(principal.getName(), request.chatId()); return service.cancel(principal.getName(), request.chatId(), draftId); }).subscribeOn(Schedulers.boundedElastic());
    }

    @ExceptionHandler(TicketService.TicketException.class)
    public ResponseEntity<ai.spring.demo.ai.playground.operations.ApiErrors.Body> handle(TicketService.TicketException exception, org.springframework.web.server.ServerWebExchange exchange) {
        return ResponseEntity.status(exception.status()).body(ai.spring.demo.ai.playground.operations.ApiErrors.classify(exception)
            .body(ai.spring.demo.ai.playground.operations.RequestTrace.id(exchange)));
    }

    public record ConfirmRequest(String chatId, Boolean confirmed) {}
    public record ChatRequest(String chatId) {}
    public record ErrorResponse(String code, String message) {}
}
