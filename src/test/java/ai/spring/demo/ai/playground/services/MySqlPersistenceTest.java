package ai.spring.demo.ai.playground.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class MySqlPersistenceTest extends DatabaseTestSupport {
    @Test void twoIndependentContextsConfirmTheSameDraftExactlyOnce() throws Exception {
        var draft = service.prepare("U1001", "two-instances", "O1001", "RETURN", "买重复了，商品未使用，包装配件完整");
        try (var second = openContext()) {
            TicketService other = second.getBean(TicketService.class);
            var pool = Executors.newFixedThreadPool(12);
            try {
                List<Callable<String>> calls = new ArrayList<>();
                for (int i=0;i<24;i++) {
                    TicketService target = i % 2 == 0 ? service : other;
                    calls.add(() -> target.confirm("U1001", "two-instances", draft.draftId(), true).ticketId());
                }
                Set<String> ids = new HashSet<>();
                for (var future : pool.invokeAll(calls)) ids.add(future.get());
                assertEquals(1, ids.size());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets", Integer.class));
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM as_ticket_events WHERE event_type='DRAFT_SUBMITTED'", Integer.class));
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void reopenedContextKeepsOrderDatesDraftExpiryAndIdempotencyRecord() {
        var order = orders.findOrderForCustomer("O1001", "U1001").orElseThrow();
        var pending = service.prepare("U1001", "pending-restart", "O1001", "RETURN", "商品未使用，包装配件完整，买重复了");
        var submitted = service.prepare("U1001", "submitted-restart", "O1002", "EXCHANGE", "键盘无法正常输入，请检测换货");
        var ticket = service.confirm("U1001", "submitted-restart", submitted.draftId(), true);
        context.close(); context = null;
        try (var restarted = openContext()) {
            var again = restarted.getBean(TicketService.class);
            assertEquals(order, restarted.getBean(OrderService.class).findOrderForCustomer("O1001", "U1001").orElseThrow());
            assertEquals(pending, again.workspace("U1001", "pending-restart").draft());
            assertEquals(ticket, again.confirm("U1001", "submitted-restart", submitted.draftId(), true));
        }
    }

    @Test void duplicateDraftUniqueConstraintIsEnforcedByMySql() {
        var draft = service.prepare("U1001", "unique-constraint", "O1001", "RETURN", "商品未使用，包装配件完整，不想要了");
        service.confirm("U1001", "unique-constraint", draft.draftId(), true);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO as_tickets(ticket_id,draft_id,customer_id,chat_id,order_id,product_name,service_type,problem_description,policy_note,status,created_at)
                SELECT 'T-duplicate',draft_id,customer_id,chat_id,order_id,product_name,service_type,problem_description,policy_note,status,created_at FROM as_tickets
                """));
    }

    @Test void auditInsertFailureRollsBackTicketAndDraftUpdateTogether() {
        var draft = service.prepare("U1001", "rollback", "O1001", "RETURN", "商品未使用，包装配件完整，不想要了");
        // 仅在专用测试库临时注入 SQL 故障，验证三张表的写入属于同一个真实事务。
        jdbc.execute("CREATE TRIGGER as_test_fail_event BEFORE INSERT ON as_ticket_events FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected audit failure'");
        try {
            assertThrows(RuntimeException.class, () -> service.confirm("U1001", "rollback", draft.draftId(), true));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets", Integer.class));
            assertEquals("DRAFT", jdbc.queryForObject("SELECT status FROM as_ticket_drafts WHERE draft_id=?", String.class, draft.draftId()));
        } finally { jdbc.execute("DROP TRIGGER as_test_fail_event"); }
        assertNotNull(service.confirm("U1001", "rollback", draft.draftId(), true));
    }
}
