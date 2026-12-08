package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.data.TicketWorkflowModels.*;
import ai.spring.demo.ai.playground.persistence.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="MYSQL_TEST_URL",matches=".+")
class WorkflowTest extends DatabaseTestSupport {
    TicketWorkflowService workflow;
    String ticketId;
    @BeforeEach void setupWorkflow() {
        workflow=context.getBean(TicketWorkflowService.class);
        jdbc.update("DELETE FROM as_users");
        context.getBean(AccountMapper.class).insert(new AccountMapper.Account("S1001","support","unused","客服 A","SUPPORT",true));
        context.getBean(AccountMapper.class).insert(new AccountMapper.Account("S1002","support2","unused","客服 B","SUPPORT",true));
        var draft=service.prepare("U1001","review-chat","O1001","RETURN","商品未使用，包装配件完整，买重复了");
        ticketId=service.confirm("U1001","review-chat",draft.draftId(),true).ticketId();
    }
    TransitionRequest command(Action action,int version) {return new TransitionRequest(action,version,UUID.randomUUID().toString(),"已经人工核实本次申请材料");}
    @Test void happyPathAndAuditAreVisibleToOwnerAndPersistAfterReopen() {
        workflow.transition("S1001",ticketId,command(Action.APPROVE,0));
        workflow.transition("S1002",ticketId,command(Action.START_PROCESSING,1));
        var done=workflow.transition("S1001",ticketId,command(Action.COMPLETE,2));
        assertEquals(Status.COMPLETED,done.ticket().status());assertEquals(3,done.ticket().version());
        assertEquals(List.of("S1001","S1002","S1001"),done.history().stream().map(History::actorId).toList());
        assertEquals(done,workflow.ownDetail("U1001",ticketId));
        assertEquals("COMPLETED",service.workspace("U1001","review-chat").tickets().get(0).status());
        assertEquals(done.ticket().reviewNote(),service.workspace("U1001","review-chat").tickets().get(0).reviewNote());
        try(var reopened=openContext()) {
            assertEquals(done,reopened.getBean(TicketWorkflowService.class).ownDetail("U1001",ticketId));
        }
        assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,command(Action.REJECT,3)));
    }
    @Test void rejectIsTerminalAndSkippingStepsCannotMutate() {
        for(Action action:List.of(Action.COMPLETE,Action.START_PROCESSING))
            assertEquals(409,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,command(action,0))).status);
        assertEquals(0,workflow.ownDetail("U1001",ticketId).history().size());
        workflow.transition("S1001",ticketId,command(Action.REJECT,0));
        for(Action action:Action.values())
            assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,command(action,1)));
        assertEquals(1,workflow.ownDetail("U1001",ticketId).history().size());
    }
    @Test void retriesAreIdempotentButReusingRequestWithDifferentContentFails() {
        var request=command(Action.APPROVE,0);
        var first=workflow.transition("S1001",ticketId,request);
        assertEquals(first,workflow.transition("S1001",ticketId,request));
        assertEquals(409,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,
            new TransitionRequest(Action.REJECT,0,request.requestId(),request.note()))).status);
        workflow.transition("S1001",ticketId,command(Action.START_PROCESSING,1));
        var retry=workflow.transition("S1001",ticketId,request);
        assertEquals(Status.PROCESSING,retry.ticket().status());assertEquals(2,retry.history().size());
    }
    @Test void rolesOwnershipAndRequiredNotesAreChecked() {
        assertEquals(403,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("U1001",ticketId,command(Action.APPROVE,0))).status);
        assertEquals(404,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.ownDetail("U2002",ticketId)).status);
        assertEquals(404,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.supportDetail("S1001","T-missing")).status);
        for(String note:List.of("","短", "x".repeat(1001)))
            assertEquals(400,assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,
                new TransitionRequest(Action.APPROVE,0,UUID.randomUUID().toString(),note))).status);
        jdbc.update("UPDATE as_users SET enabled=false WHERE user_id='S1001'");
        assertThrows(TicketWorkflowService.WorkflowException.class,()->workflow.transition("S1001",ticketId,command(Action.APPROVE,0)));
        assertEquals(0,workflow.ownDetail("U1001",ticketId).ticket().version());
    }
    @Test void twoIndependentContextsCannotOverwriteEachOthersReview() throws Exception {
        try(var other=openContext()) {
            var second=other.getBean(TicketWorkflowService.class);
            var pool=Executors.newFixedThreadPool(2);var latch=new CountDownLatch(1);
            try {
                Callable<Integer> approve=()->{latch.await();try{workflow.transition("S1001",ticketId,command(Action.APPROVE,0));return 200;}catch(TicketWorkflowService.WorkflowException e){return e.status;}};
                Callable<Integer> reject=()->{latch.await();try{second.transition("S1002",ticketId,command(Action.REJECT,0));return 200;}catch(TicketWorkflowService.WorkflowException e){return e.status;}};
                var a=pool.submit(approve);var b=pool.submit(reject);latch.countDown();
                assertEquals(Set.of(200,409),new HashSet<>(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))));
                assertEquals(1,workflow.ownDetail("U1001",ticketId).history().size());
            } finally {pool.shutdownNow();}
        }
    }
    @Test void auditFailureRollsBackStatusVersionAndNote() {
        jdbc.execute("CREATE TRIGGER as_test_fail_action BEFORE INSERT ON as_ticket_actions FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='injected audit failure'");
        try {assertThrows(RuntimeException.class,()->workflow.transition("S1001",ticketId,command(Action.APPROVE,0)));}
        finally {jdbc.execute("DROP TRIGGER as_test_fail_action");}
        var detail=workflow.ownDetail("U1001",ticketId);
        assertEquals(Status.PENDING_REVIEW,detail.ticket().status());assertEquals(0,detail.ticket().version());
        assertNull(detail.ticket().reviewNote());assertTrue(detail.history().isEmpty());
    }
}
