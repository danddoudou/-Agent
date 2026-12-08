package ai.spring.demo.ai.playground.persistence;

import ai.spring.demo.ai.playground.data.TicketWorkflowModels.*;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface TicketWorkflowMapper {
    String COLUMNS="ticket_id,customer_id,order_id,product_name,service_type,problem_description,policy_note,status,version,review_note,created_at";
    String HISTORY="action_id,request_id,actor_id,actor_name,action,from_status,to_status,expected_version,note,created_at";
    @Select("SELECT "+COLUMNS+" FROM as_tickets WHERE ticket_id=#{id} FOR UPDATE")
    TicketSnapshot lock(String id);
    @Select("SELECT "+COLUMNS+" FROM as_tickets WHERE ticket_id=#{id}")
    TicketSnapshot find(String id);
    @Select("SELECT "+COLUMNS+" FROM as_tickets WHERE ticket_id=#{id} AND customer_id=#{customerId}")
    TicketSnapshot findOwned(@Param("id") String id,@Param("customerId") String customerId);
    @Select("SELECT "+HISTORY+" FROM as_ticket_actions WHERE ticket_id=#{id} ORDER BY expected_version")
    List<History> history(String id);
    @Select("SELECT "+HISTORY+" FROM as_ticket_actions WHERE ticket_id=#{id} AND request_id=#{requestId}")
    History findRequest(@Param("id") String id,@Param("requestId") String requestId);
    @Update("UPDATE as_tickets SET status=#{status},review_note=#{note},version=version+1 WHERE ticket_id=#{id} AND version=#{version}")
    int advance(@Param("id") String id,@Param("version") int version,@Param("status") Status status,@Param("note") String note);
    @Insert("INSERT INTO as_ticket_actions(ticket_id,"+HISTORY+") VALUES(#{id},#{h.actionId},#{h.requestId},#{h.actorId},#{h.actorName},#{h.action},#{h.fromStatus},#{h.toStatus},#{h.expectedVersion},#{h.note},#{h.createdAt})")
    void insertHistory(@Param("id") String id,@Param("h") History history);
}
