package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.data.Order;
import ai.spring.demo.ai.playground.data.OrderStatus;
import ai.spring.demo.ai.playground.data.TicketModels.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.BeforeEach;
import ai.spring.demo.ai.playground.services.DatabaseTestSupport;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class TicketServiceTest extends DatabaseTestSupport {

    private Draft prepare() { return service.prepare("U1001", "chat-a", "O1001", "RETURN", "不想要了，未使用且包装配件完整"); }
    private void fails(String code, Runnable call) {
        assertEquals(code, assertThrows(TicketService.TicketException.class, call::run).code());
    }

    @Test void draftDoesNotCreateATicketAndRequiresExplicitConfirmation() {
        Draft draft = prepare();
        assertEquals(DraftStatus.DRAFT, draft.status());
        assertTrue(service.workspace("U1001", "chat-a").tickets().isEmpty());
        fails("CONFIRMATION_REQUIRED", () -> service.confirm("U1001", "chat-a", draft.draftId(), false));
        Ticket ticket = service.confirm("U1001", "chat-a", draft.draftId(), true);
        assertEquals("PENDING_REVIEW", ticket.status());
        assertEquals(draft.problemDescription(), ticket.problemDescription());
        assertEquals(ticket.ticketId(), service.workspace("U1001", "chat-a").draft().ticketId());
    }

    @Test void concurrentRetriesCreateExactlyOneTicketEvenAfterOriginalExpiry() throws Exception {
        Draft draft = prepare();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Ticket>> calls = new ArrayList<>();
            for (int i = 0; i < 24; i++) calls.add(() -> service.confirm("U1001", "chat-a", draft.draftId(), true));
            Set<String> ids = new HashSet<>();
            for (Future<Ticket> result : executor.invokeAll(calls)) ids.add(result.get().ticketId());
            assertEquals(1, ids.size());
            assertEquals(1, service.workspace("U1001", "chat-a").tickets().size());
            clock.advance(Duration.ofHours(1));
            assertTrue(ids.contains(service.confirm("U1001", "chat-a", draft.draftId(), true).ticketId()));
        } finally { executor.shutdownNow(); }
    }

    @Test void repeatedPreparationReusesDraftButEditingInvalidatesOldConfirmation() {
        Draft first = prepare();
        assertEquals(first.draftId(), prepare().draftId());
        Draft edited = service.prepare("U1001", "chat-a", "O1001", "RETURN", "买重复了，未使用且包装配件完整");
        assertNotEquals(first.draftId(), edited.draftId());
        fails("DRAFT_REPLACED", () -> service.confirm("U1001", "chat-a", first.draftId(), true));
        assertEquals(edited.draftId(), service.confirm("U1001", "chat-a", edited.draftId(), true).draftId());
    }

    @Test void cancelledAndExpiredDraftsCannotBeSubmitted() {
        Draft first = prepare();
        service.cancel("U1001", "chat-a", first.draftId());
        fails("DRAFT_CANCELLED", () -> service.confirm("U1001", "chat-a", first.draftId(), true));
        Draft next = prepare();
        clock.advance(Duration.ofMinutes(30));
        fails("DRAFT_EXPIRED", () -> service.confirm("U1001", "chat-a", next.draftId(), true));
        assertTrue(service.workspace("U1001", "chat-a").tickets().isEmpty());
    }

    @Test void ownershipAndChatScopeAreEnforcedOnAllOperations() {
        Draft draft = prepare();
        fails("NOT_FOUND", () -> service.prepare("U1001", "chat-a", "O2001", "REPAIR", "无法正常使用，需要维修"));
        for (String[] scope : List.of(new String[]{"U2002", "chat-a"}, new String[]{"U1001", "chat-b"})) {
            fails("DRAFT_NOT_FOUND", () -> service.confirm(scope[0], scope[1], draft.draftId(), true));
            fails("DRAFT_NOT_FOUND", () -> service.cancel(scope[0], scope[1], draft.draftId()));
            assertNull(service.workspace(scope[0], scope[1]).draft());
            assertTrue(service.workspace(scope[0], scope[1]).tickets().isEmpty());
        }
    }

    @Test void validatesRequiredFieldsAndClearPolicyRestrictions() {
        fails("UNAUTHENTICATED", () -> service.prepare(null, "chat-a", "O1001", "RETURN", "商品未使用"));
        fails("INVALID_CHAT_ID", () -> service.prepare("U1001", "", "O1001", "RETURN", "商品未使用"));
        fails("INVALID_TYPE", () -> service.prepare("U1001", "chat-a", "O1001", "REFUND_NOW", "商品未使用"));
        fails("INVALID_DESCRIPTION", () -> service.prepare("U1001", "chat-a", "O1001", "RETURN", "退货"));
        fails("NOT_RECEIVED", () -> service.prepare("U1001", "chat-a", "O1005", "RETURN", "商品不想要了"));
        fails("CUSTOMIZED_RETURN", () -> service.prepare("U1001", "chat-a", "O1006", "RETURN", "商品不想要了"));
        fails("RETURN_WINDOW_EXCEEDED", () -> service.prepare("U1001", "chat-a", "O1002", "RETURN", "商品不想要了"));
        fails("EXCHANGE_WINDOW_EXCEEDED", () -> service.prepare("U1001", "chat-a", "O1003", "EXCHANGE", "无法正常使用"));
        assertTrue(service.prepare("U1001", "chat-a", "O1004", "REPAIR", "无法开机，需要检测维修").policyNote().contains("另行取得用户同意"));
    }

    @Test void confirmationRechecksOrderOwnership() {
        Draft draft = prepare();
        jdbc.update("UPDATE as_orders SET customer_id='U2002' WHERE order_id='O1001'");
        fails("NOT_FOUND", () -> service.confirm("U1001", "chat-a", draft.draftId(), true));
        assertTrue(service.workspace("U1001", "chat-a").tickets().isEmpty());
    }

    @Test void confirmationRechecksPolicyWhenDateChangesBeforeExpiry() {
        clock.now = LocalDate.now(clock).atTime(23, 50).atZone(clock.getZone()).toInstant();
        jdbc.update("UPDATE as_orders SET received_date=? WHERE order_id='O1001'", LocalDate.now(clock).minusDays(7));
        Draft draft = prepare();
        clock.advance(Duration.ofMinutes(15));
        fails("RETURN_WINDOW_EXCEEDED", () -> service.confirm("U1001", "chat-a", draft.draftId(), true));
    }
}
