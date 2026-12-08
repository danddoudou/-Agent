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

import ai.spring.demo.ai.playground.operations.*;
import ai.spring.demo.ai.playground.services.ChatSessionService;
import org.springframework.http.*;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import org.springframework.web.server.ServerWebExchange;
import java.util.Map;

@RestController
@RequestMapping("/api/assistant")
public class AssistantController {
    private final ChatExecution agent;
    private final ChatSessionService sessions;
    public AssistantController(ChatExecution agent, ChatSessionService sessions) {
        this.agent=agent; this.sessions=sessions;
    }
    // 聊天可能调用草稿写入工具，使用 POST + CSRF，不再通过 GET 触发业务操作。
    @PostMapping(path="/chat", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public Mono<ResponseEntity<Flux<ServerSentEvent<Object>>>> chat(@RequestBody ChatRequest request, Principal principal,ServerWebExchange exchange) {
        return Mono.fromCallable(() -> {
            sessions.requireOwned(principal.getName(), request.chatId());
            if(request.userMessage()==null || request.userMessage().isBlank() || request.userMessage().length()>4000)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"消息长度须为 1 到 4000 字符");
            return principal.getName();
        }).subscribeOn(Schedulers.boundedElastic())
          .map(userId -> {
              String traceId=RequestTrace.id(exchange);
              Flux<ServerSentEvent<Object>> stream=Flux.concat(
                  Mono.just(event("start",Map.of("traceId",traceId))),
                  Flux.defer(()->agent.chat(userId,request.chatId(),request.userMessage()))
                      .map(text->event("delta",Map.of("text",text))),
                  Mono.just(event("done",Map.of("traceId",traceId))))
                  .onErrorResume(error->{
                      var failure=ApiErrors.model(error);
                      org.slf4j.LoggerFactory.getLogger(getClass()).warn("chat_failed traceId={} code={} exceptionType={}",traceId,failure.code(),error.getClass().getSimpleName());
                      return Mono.just(event("error",failure.body(traceId)));
                  });
              return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Accel-Buffering","no")
                  .contentType(MediaType.TEXT_EVENT_STREAM).body(stream);
          });
    }
    private static ServerSentEvent<Object> event(String name,Object data) {return ServerSentEvent.builder(data).event(name).build();}
    public record ChatRequest(String chatId,String userMessage) {}
}
