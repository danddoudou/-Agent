package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.client.*;
import ai.spring.demo.ai.playground.operations.*;
import ai.spring.demo.ai.playground.persistence.*;
import ai.spring.demo.ai.playground.security.SecurityConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.reactive.server.*;
import org.springframework.web.reactive.config.EnableWebFlux;
import reactor.core.publisher.Flux;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实 MySQL + 完整 Security WebFilterChain；只替换计费的模型调用。 */
@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL",matches=".+")
class SecurityIntegrationTest extends DatabaseTestSupport {
    private WebTestClient client;
    private ChatExecution agent;
    private final String password="Test-only-long-password!";
    @Override protected AnnotationConfigApplicationContext openContext() {
        return new AnnotationConfigApplicationContext(WebConfig.class);
    }
    @org.springframework.boot.test.context.TestConfiguration @EnableWebFlux
    @Import({DatabaseConfig.class,SecurityConfig.class,AuthController.class,OrderController.class,
        TicketController.class,AssistantController.class,ChatSessionController.class,SupportController.class,TicketDetailController.class,WorkflowExceptionHandler.class,ApiExceptionHandler.class,RequestTrace.class,OperationsController.class,OperationsMonitor.class})
    static class WebConfig {
        @Bean org.springframework.web.server.session.WebSessionManager webSessionManager(org.springframework.web.server.session.WebSessionIdResolver resolver) {
            var manager=new org.springframework.web.server.session.DefaultWebSessionManager();
            manager.setSessionIdResolver(resolver);return manager;
        }
        @Bean ChatSessionService sessions(ChatSessionMapper mapper, TestClock clock) {return new ChatSessionService(mapper,clock);}
        @Bean io.micrometer.core.instrument.MeterRegistry meterRegistry(){return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();}
        @Bean ChatExecution assistant() {return mock(ChatExecution.class);}
    }
    @BeforeEach void setupSecurity() {
        client=WebTestClient.bindToApplicationContext(context).configureClient().responseTimeout(Duration.ofSeconds(15)).build();
        agent=context.getBean(ChatExecution.class);
        jdbc.update("DELETE FROM as_users");
        var accounts=context.getBean(AccountMapper.class);
        String hash=context.getBean(PasswordEncoder.class).encode(password);
        accounts.insert(new AccountMapper.Account("U1001","alice",hash,"A","CUSTOMER",true));
        accounts.insert(new AccountMapper.Account("U2002","bob",hash,"B","CUSTOMER",true));
        accounts.insert(new AccountMapper.Account("S1001","support",hash,"客服","SUPPORT",true));
    }
    private class Session {
        String cookie="", header,token;
        void csrf() {
            var response=client.get().uri("/api/auth/csrf").cookie("AS_SESSION",cookie).exchange()
                .expectStatus().isOk().expectBody(AuthController.CsrfResponse.class).returnResult();
            save(response); header=response.getResponseBody().headerName(); token=response.getResponseBody().token();
        }
        void save(EntityExchangeResult<?> result) {
            var value=result.getResponseCookies().getFirst("AS_SESSION");
            if(value!=null) cookie=value.getValue();
        }
        WebTestClient.ResponseSpec get(String url) {return client.get().uri(url).cookie("AS_SESSION",cookie).exchange();}
        WebTestClient.ResponseSpec post(String url,Object body) {
            csrf();return client.post().uri(url).cookie("AS_SESSION",cookie).header(header,token)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
        }
        String createChat() {
            return post("/api/chat-sessions",Map.of()).expectStatus().isOk()
                .expectBody(ChatSessionMapper.ChatSession.class).returnResult().getResponseBody().chatId();
        }
    }
    private Session login(String username) {
        Session session=new Session();session.csrf(); String before=session.cookie;
        var result=client.post().uri("/api/auth/login").cookie("AS_SESSION",session.cookie).header(session.header,session.token)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).bodyValue("username="+username+"&password="+password)
            .exchange().expectStatus().isNoContent().expectBody().returnResult();
        session.save(result); assertNotEquals(before,session.cookie,"登录后必须轮换 Session ID");
        return session;
    }
    @Test void anonymousCannotReachBusinessEndpointsAndInvalidLoginIsUniform() {
        for(String url:List.of("/api/orders","/api/tickets/workspace?chatId=test","/api/chat-sessions","/api/support/tickets","/api/auth/me"))
            client.get().uri(url).exchange().expectStatus().isUnauthorized();
        Session guest=new Session(); guest.csrf();
        guest.post("/api/assistant/chat",Map.of("chatId","test","userMessage","hello")).expectStatus().isUnauthorized();
        guest.post("/api/tickets/drafts/D-fake/confirm",Map.of("chatId","test","confirmed",true)).expectStatus().isUnauthorized();
        for(String name:List.of("alice","does-not-exist")) {
            client.post().uri("/api/auth/login").cookie("AS_SESSION",guest.cookie).header(guest.header,guest.token)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).bodyValue("username="+name+"&password=incorrect")
                .exchange().expectStatus().isUnauthorized().expectBody().jsonPath("$.message").isEqualTo("用户名或密码错误");
        }
        verifyNoInteractions(agent);
    }
    @Test void identityIsServerOwnedAndCustomerAndSupportPermissionsAreSeparate() {
        Session alice=login("alice"),bob=login("bob"),support=login("support");
        alice.get("/api/orders?customerId=U2002").expectStatus().isOk().expectBody()
            .jsonPath("$.length()").isEqualTo(6).jsonPath("$[0].customerId").isEqualTo("U1001");
        bob.get("/api/orders?customerId=U1001").expectStatus().isOk().expectBody()
            .jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].orderId").isEqualTo("O2001");
        alice.get("/api/auth/me").expectStatus().isOk().expectBody().jsonPath("$.userId").isEqualTo("U1001")
            .jsonPath("$.passwordHash").doesNotExist();
        assertTrue(jdbc.queryForObject("SELECT password_hash FROM as_users WHERE user_id='U1001'",String.class).startsWith("$2"));
        alice.get("/api/support/tickets").expectStatus().isForbidden();
        support.get("/api/support/tickets").expectStatus().isOk();
        support.get("/api/orders").expectStatus().isForbidden();
        support.post("/api/chat-sessions",Map.of()).expectStatus().isForbidden();
        alice.get("/unlisted-endpoint").expectStatus().isForbidden();
    }
    @Test void foreignChatCannotReadWorkspaceOrCallModelAndInjectedIdentityIsIgnored() {
        Session alice=login("alice"),bob=login("bob");
        String chat=alice.createChat();
        bob.get("/api/chat-sessions").expectStatus().isOk().expectBody().jsonPath("$.length()").isEqualTo(0);
        bob.get("/api/tickets/workspace?chatId="+chat).expectStatus().isNotFound();
        bob.post("/api/assistant/chat",Map.of("chatId",chat,"userMessage","hello","customerId","U1001"))
            .expectStatus().isNotFound();
        verifyNoInteractions(agent);
        when(agent.chat("U1001",chat,"hello")).thenReturn(Flux.just("你好"));
        alice.post("/api/assistant/chat",Map.of("chatId",chat,"userMessage","hello","customerId","U2002"))
            .expectStatus().isOk().expectBody(String.class).value(body -> assertTrue(body.contains("你好")));
        verify(agent).chat("U1001",chat,"hello");
        alice.get("/api/assistant/chat?chatId="+chat+"&userMessage=hello").expectStatus().isEqualTo(405);
    }
    @Test void foreignDraftCannotBeConfirmedOrCancelledEvenWithOwnChat() {
        Session alice=login("alice"),bob=login("bob");
        String aChat=alice.createChat(),bChat=bob.createChat();
        var draft=service.prepare("U1001",aChat,"O1001","RETURN","商品未使用，包装配件完整，不想要了");
        String path="/api/tickets/drafts/"+draft.draftId();
        for(String chat:List.of(aChat,bChat)) {
            bob.post(path+"/confirm",Map.of("chatId",chat,"confirmed",true,"customerId","U1001")).expectStatus().isNotFound();
            bob.post(path+"/cancel",Map.of("chatId",chat)).expectStatus().isNotFound();
        }
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets",Integer.class));
        alice.post(path+"/confirm",Map.of("chatId",aChat,"confirmed",true)).expectStatus().isOk();
        alice.post(path+"/confirm",Map.of("chatId",aChat,"confirmed",true)).expectStatus().isOk();
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets",Integer.class));
        bob.get("/api/tickets/workspace?chatId="+bChat).expectStatus().isOk().expectBody().jsonPath("$.tickets.length()").isEqualTo(0);
    }
    @Test void csrfIsRequiredForEveryMutationAndLogoutInvalidatesOldSession() {
        Session alice=login("alice");String chat=alice.createChat();
        for(String path:List.of("/api/chat-sessions","/api/assistant/chat","/api/tickets/drafts/D-test/confirm",
            "/api/tickets/drafts/D-test/cancel","/api/auth/logout")) {
            client.post().uri(path).cookie("AS_SESSION",alice.cookie).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("chatId",chat,"userMessage","hello","confirmed",true)).exchange().expectStatus().isForbidden();
        }
        client.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .bodyValue("username=alice&password="+password).exchange().expectStatus().isForbidden();
        verifyNoInteractions(agent);
        alice.post("/api/auth/logout",Map.of()).expectStatus().isNoContent();
        alice.get("/api/orders").expectStatus().isUnauthorized();
        alice.get("/api/auth/me").expectStatus().isUnauthorized();
    }
    @Test void workflowEndpointsRequireSupportAndCsrfAndDetailsRequireOwnership() {
        Session alice=login("alice"),bob=login("bob"),support=login("support");
        String chat=alice.createChat();
        var draft=service.prepare("U1001",chat,"O1001","RETURN","商品未使用且包装完整，买重复了");
        var ticket=service.confirm("U1001",chat,draft.draftId(),true);
        String detail="/api/tickets/"+ticket.ticketId();
        String supportDetail="/api/support/tickets/"+ticket.ticketId();
        String action=supportDetail+"/actions";
        var command=Map.of("action","REJECT","expectedVersion",0,"requestId",UUID.randomUUID().toString(),
            "note","审核材料不充分，请重新补充申请","actorId","U2002");
        client.get().uri(detail).exchange().expectStatus().isUnauthorized();
        bob.get(detail).expectStatus().isNotFound();
        alice.get(supportDetail).expectStatus().isForbidden();
        alice.post(action,command).expectStatus().isForbidden();
        client.post().uri(action).cookie("AS_SESSION",support.cookie).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(command).exchange().expectStatus().isForbidden();
        support.get(supportDetail).expectStatus().isOk().expectBody().jsonPath("$.ticket.version").isEqualTo(0);
        support.post(action,command).expectStatus().isOk().expectBody().jsonPath("$.ticket.status").isEqualTo("REJECTED")
            .jsonPath("$.history[0].actorId").isEqualTo("S1001");
        support.post(action,command).expectStatus().isOk().expectBody().jsonPath("$.history.length()").isEqualTo(1);
        alice.get(detail).expectStatus().isOk().expectBody().jsonPath("$.history[0].note").isEqualTo(command.get("note"));
        alice.get("/api/tickets/workspace?chatId="+chat).expectStatus().isOk().expectBody()
            .jsonPath("$.tickets[0].status").isEqualTo("REJECTED").jsonPath("$.tickets[0].reviewNote").isEqualTo(command.get("note"));
    }

    @Test void errorsAndStreamTerminationAreStructuredAndRedacted() {
        client.get().uri("/api/orders").header("X-Request-Id","forged-client-value").exchange()
            .expectStatus().isUnauthorized().expectHeader().value("X-Request-Id",id->assertNotEquals("forged-client-value",id))
            .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED").jsonPath("$.traceId").isNotEmpty();
        Session alice=login("alice");String chat=alice.createChat();
        alice.post("/api/assistant/chat",Map.of("chatId",chat,"userMessage",""))
            .expectStatus().isBadRequest().expectBody().jsonPath("$.code").isEqualTo("INVALID_REQUEST");
        alice.csrf();
        client.post().uri("/api/assistant/chat").cookie("AS_SESSION",alice.cookie).header(alice.header,alice.token)
            .contentType(MediaType.APPLICATION_JSON).bodyValue("{bad-json-secret").exchange().expectStatus().isBadRequest()
            .expectBody(String.class).value(body->{assertTrue(body.contains("INVALID_REQUEST"));assertFalse(body.contains("bad-json-secret"));});
        when(agent.chat("U1001",chat,"fail")).thenReturn(Flux.concat(Flux.just("部分内容"),Flux.error(new RuntimeException("sk-secret-password-SQL"))));
        alice.post("/api/assistant/chat",Map.of("chatId",chat,"userMessage","fail")).expectStatus().isOk()
            .expectBody(String.class).value(body->{
                assertTrue(body.contains("event:start"));assertTrue(body.contains("event:delta"));assertTrue(body.contains("event:error"));
                assertFalse(body.contains("event:done"));assertFalse(body.contains("sk-secret"));assertTrue(body.contains("traceId"));
            });
    }
    @Test void operationsAndScrapingNeverGrantCustomerOrAnonymousAccess() {
        client.get().uri("/api/support/operations").exchange().expectStatus().isUnauthorized();
        login("alice").get("/api/support/operations").expectStatus().isForbidden();
        login("support").get("/api/support/operations").expectStatus().isOk().expectBody().jsonPath("$.windowCompleted").isEqualTo(0);
        client.get().uri("/actuator/prometheus").exchange().expectStatus().isUnauthorized();
        client.get().uri("/actuator/prometheus").headers(h->h.setBasicAuth("metrics","short-invalid-token")).exchange().expectStatus().isUnauthorized();
        login("support").get("/actuator/env").expectStatus().isForbidden();
    }

}
