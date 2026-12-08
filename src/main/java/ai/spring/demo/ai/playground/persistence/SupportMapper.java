package ai.spring.demo.ai.playground.persistence;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;
@Mapper
public interface SupportMapper {
    @Select("SELECT ticket_id,customer_id,order_id,service_type,problem_description,status,created_at FROM as_tickets ORDER BY created_at DESC,ticket_id DESC LIMIT 100")
    List<SupportTicket> recentTickets();
    record SupportTicket(String ticketId,String customerId,String orderId,String serviceType,String problemDescription,String status,Instant createdAt) {}
}
