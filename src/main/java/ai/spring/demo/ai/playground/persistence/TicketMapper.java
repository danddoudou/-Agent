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

package ai.spring.demo.ai.playground.persistence;

import ai.spring.demo.ai.playground.data.TicketModels.*;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;

/** SQL 全部使用参数绑定。调用锁查询的方法必须处于 Spring 事务中。 */
@Mapper
public interface TicketMapper {
    String DRAFT_COLUMNS = "draft_id, order_id, product_name, service_type, problem_description, policy_note, status, created_at, expires_at, ticket_id";
    String TICKET_COLUMNS = "ticket_id, draft_id, order_id, product_name, service_type, problem_description, policy_note, status, created_at, review_note";

    @Insert("INSERT INTO as_conversation_state(customer_id,chat_id) VALUES(#{customerId},#{chatId}) ON DUPLICATE KEY UPDATE chat_id=VALUES(chat_id)")
    void ensureScope(@Param("customerId") String customerId, @Param("chatId") String chatId);
    @Select("SELECT latest_draft_id FROM as_conversation_state WHERE customer_id=#{customerId} AND chat_id=#{chatId} FOR UPDATE")
    String lockScope(@Param("customerId") String customerId, @Param("chatId") String chatId);
    @Update("UPDATE as_conversation_state SET latest_draft_id=#{draftId} WHERE customer_id=#{customerId} AND chat_id=#{chatId}")
    void setLatest(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("draftId") String draftId);

    @Select("SELECT " + DRAFT_COLUMNS + " FROM as_ticket_drafts WHERE customer_id=#{customerId} AND chat_id=#{chatId} AND draft_id=#{draftId} FOR UPDATE")
    Draft lockDraft(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("draftId") String draftId);
    @Insert("INSERT INTO as_ticket_drafts(customer_id,chat_id," + DRAFT_COLUMNS + ") VALUES(#{customerId},#{chatId},#{draft.draftId},#{draft.orderId},#{draft.productName},#{draft.serviceType},#{draft.problemDescription},#{draft.policyNote},#{draft.status},#{draft.createdAt},#{draft.expiresAt},#{draft.ticketId})")
    void insertDraft(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("draft") Draft draft);
    @Update("UPDATE as_ticket_drafts SET status=#{draft.status},ticket_id=#{draft.ticketId} WHERE customer_id=#{customerId} AND chat_id=#{chatId} AND draft_id=#{draft.draftId}")
    int updateDraft(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("draft") Draft draft);

    @Insert("INSERT INTO as_tickets(customer_id,chat_id," + TICKET_COLUMNS + ") VALUES(#{customerId},#{chatId},#{ticket.ticketId},#{ticket.draftId},#{ticket.orderId},#{ticket.productName},#{ticket.serviceType},#{ticket.problemDescription},#{ticket.policyNote},#{ticket.status},#{ticket.createdAt},#{ticket.reviewNote})")
    void insertTicket(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("ticket") Ticket ticket);
    @Select("SELECT " + TICKET_COLUMNS + " FROM as_tickets WHERE customer_id=#{customerId} AND chat_id=#{chatId} AND draft_id=#{draftId}")
    Ticket findTicketByDraft(@Param("customerId") String customerId, @Param("chatId") String chatId, @Param("draftId") String draftId);
    @Select("SELECT " + TICKET_COLUMNS + " FROM as_tickets WHERE customer_id=#{customerId} AND chat_id=#{chatId} ORDER BY created_at DESC,ticket_id")
    List<Ticket> listTickets(@Param("customerId") String customerId, @Param("chatId") String chatId);

    @Insert("INSERT INTO as_ticket_events(event_id,customer_id,chat_id,draft_id,ticket_id,event_type,from_status,to_status,created_at) VALUES(#{eventId},#{customerId},#{chatId},#{draftId},#{ticketId},#{eventType},#{fromStatus},#{toStatus},#{createdAt})")
    void insertEvent(@Param("eventId") String eventId, @Param("customerId") String customerId,
            @Param("chatId") String chatId, @Param("draftId") String draftId, @Param("ticketId") String ticketId,
            @Param("eventType") String eventType, @Param("fromStatus") String fromStatus,
            @Param("toStatus") String toStatus, @Param("createdAt") Instant createdAt);
}
