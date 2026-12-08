package ai.spring.demo.ai.playground.data;

import java.time.Instant;
import java.util.List;

public final class TicketWorkflowModels {
    private TicketWorkflowModels() {}
    public enum Status { PENDING_REVIEW, APPROVED, REJECTED, PROCESSING, COMPLETED }
    public enum Action { APPROVE, REJECT, START_PROCESSING, COMPLETE }
    public record TicketSnapshot(String ticketId,String customerId,String orderId,String productName,
        String serviceType,String problemDescription,String policyNote,Status status,int version,
        String reviewNote,Instant createdAt) {}
    public record History(String actionId,String requestId,String actorId,String actorName,Action action,
        Status fromStatus,Status toStatus,int expectedVersion,String note,Instant createdAt) {}
    public record Detail(TicketSnapshot ticket,List<History> history) {}
    // 请求不能指定 actorId、customerId 或任意目标状态。
    public record TransitionRequest(Action action,Integer expectedVersion,String requestId,String note) {}
}
