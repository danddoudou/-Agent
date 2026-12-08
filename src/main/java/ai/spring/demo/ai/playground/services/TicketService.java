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

package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.data.Order;
import ai.spring.demo.ai.playground.data.OrderStatus;
import ai.spring.demo.ai.playground.data.TicketModels.*;
import ai.spring.demo.ai.playground.persistence.TicketMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** 状态转换由数据库事务和会话行锁串行化，可跨 JVM；工单表另有 draft_id 唯一约束。 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = TicketService.TicketException.class)
public class TicketService {
    private static final Duration DRAFT_TTL = Duration.ofMinutes(30);
    private final OrderService orderService;
    private final TicketMapper store;
    private final Clock clock;

    public TicketService(OrderService orderService, TicketMapper store, Clock clock) {
        this.orderService = orderService;
        this.store = store;
        this.clock = clock;
    }

    public Draft prepare(String customerId, String chatId, String orderId, String type, String description) {
        Scope scope = scope(customerId, chatId);
        String normalizedId = orderId == null ? "" : orderId.trim().toUpperCase(Locale.ROOT);
        if (!normalizedId.matches("O[0-9]{4,12}")) throw error("INVALID_ORDER_ID", "请提供正确的订单号，例如 O1001。", 400);
        ServiceType serviceType;
        try { serviceType = ServiceType.valueOf(type == null ? "" : type.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException exception) { throw error("INVALID_TYPE", "请选择无理由退货、质量问题换货或维修。", 400); }
        String problem = description == null ? "" : description.trim();
        if (problem.length() < 5 || problem.length() > 1000) throw error("INVALID_DESCRIPTION", "请提供 5 至 1000 字的问题描述或申请原因。", 400);

        String latestId = lockScope(scope);
        Order order = ownedOrder(normalizedId, customerId);
        String note = validatePolicy(order, serviceType);
        Draft previous = latestId == null ? null : expire(scope, accessible(scope, latestId));
        if (previous != null && previous.status() == DraftStatus.DRAFT) {
            if (previous.orderId().equals(normalizedId) && previous.serviceType() == serviceType
                    && previous.problemDescription().equals(problem)) return previous;
            transition(scope, previous, DraftStatus.REPLACED, null);
        }
        Instant now = Instant.ofEpochMilli(clock.millis());
        Draft draft = new Draft("D-" + UUID.randomUUID(), normalizedId, order.productName(), serviceType,
                problem, note, DraftStatus.DRAFT, now, now.plus(DRAFT_TTL), null);
        store.insertDraft(customerId, chatId, draft);
        store.setLatest(customerId, chatId, draft.draftId());
        event(scope, draft, null, "DRAFT_CREATED");
        return draft;
    }

    /** 工单写入、草稿提交和审计记录在同一事务中成功或一起回滚。 */
    public Ticket confirm(String customerId, String chatId, String draftId, boolean confirmed) {
        Scope scope = scope(customerId, chatId);
        if (!confirmed) throw error("CONFIRMATION_REQUIRED", "请核对草稿并明确确认创建。", 400);
        lockScope(scope);
        Draft draft = expire(scope, accessible(scope, draftId));
        if (draft.status() == DraftStatus.SUBMITTED) {
            Ticket existing = store.findTicketByDraft(customerId, chatId, draftId);
            if (existing == null) throw new IllegalStateException("Submitted draft has no ticket");
            return existing;
        }
        requirePending(draft);
        Order order = ownedOrder(draft.orderId(), customerId);
        validatePolicy(order, draft.serviceType());
        Ticket ticket = new Ticket("T-" + UUID.randomUUID(), draft.draftId(), draft.orderId(),
                draft.productName(), draft.serviceType(), draft.problemDescription(), draft.policyNote(),
                "PENDING_REVIEW", Instant.ofEpochMilli(clock.millis()), null);
        store.insertTicket(customerId, chatId, ticket);
        transition(scope, draft, DraftStatus.SUBMITTED, ticket.ticketId());
        return ticket;
    }

    public Draft cancel(String customerId, String chatId, String draftId) {
        Scope scope = scope(customerId, chatId);
        lockScope(scope);
        Draft draft = expire(scope, accessible(scope, draftId));
        if (draft.status() == DraftStatus.CANCELLED) return draft;
        requirePending(draft);
        return transition(scope, draft, DraftStatus.CANCELLED, null);
    }

    public Workspace workspace(String customerId, String chatId) {
        Scope scope = scope(customerId, chatId);
        String latestId = lockScope(scope);
        Draft draft = latestId == null ? null : expire(scope, accessible(scope, latestId));
        return new Workspace(draft, store.listTickets(customerId, chatId));
    }

    private String lockScope(Scope scope) {
        store.ensureScope(scope.customerId(), scope.chatId());
        return store.lockScope(scope.customerId(), scope.chatId());
    }

    private Order ownedOrder(String id, String customerId) {
        return orderService.lockOrderForCustomer(id, customerId)
                .orElseThrow(() -> error("NOT_FOUND", "未找到可访问的订单，请核对订单号。", 404));
    }

    private String validatePolicy(Order order, ServiceType type) {
        if (order.status() != OrderStatus.RECEIVED || order.receivedDate() == null) {
            throw error("NOT_RECEIVED", "订单尚未签收，当前退换修流程暂不受理；请先核实签收状态。", 409);
        }
        long days = ChronoUnit.DAYS.between(order.receivedDate(), LocalDate.now(clock));
        if (days < 0) throw error("INVALID_RECEIPT_DATE", "签收日期异常，请核实订单。", 409);
        return switch (type) {
            case RETURN -> {
                if (order.customized()) throw error("CUSTOMIZED_RETURN", "模拟规则 R1：定制商品不支持无理由退货。", 409);
                if (days > 7) throw error("RETURN_WINDOW_EXCEEDED", "模拟规则 R1：已超过签收后 7 天的无理由退货期限。", 409);
                yield "无理由退货申请，商品须未使用且商品、包装、配件完整，仍需审核；寄回运费由用户承担。[R1][R4]";
            }
            case EXCHANGE -> {
                if (days > 15) throw error("EXCHANGE_WINDOW_EXCEEDED", "模拟规则 R2：已超过签收后 15 天的质量问题换货期限。", 409);
                yield "质量问题换货申请，故障原因待审核，后续需补充照片；当前页面暂不支持上传。不能保证换货或退款成功。[R2]";
            }
            case REPAIR -> days > 365
                    ? "已超出 365 天保修期，须检测报价并另行取得用户同意；创建工单不授权收费。[R3]"
                    : "维修申请，非人为故障是否属于保修须检测审核；如需收费，须另行报价并取得用户同意。[R3]";
        };
    }

    private Scope scope(String customerId, String chatId) {
        if (customerId == null || customerId.isBlank()) throw error("UNAUTHENTICATED", "缺少当前用户身份。", 401);
        if (chatId == null || !chatId.matches("[A-Za-z0-9_-]{1,100}")) {
            throw error("INVALID_CHAT_ID", "会话标识无效，请刷新页面后重试。", 400);
        }
        return new Scope(customerId, chatId);
    }


    private Draft accessible(Scope scope, String id) {
        Draft draft = id == null ? null : store.lockDraft(scope.customerId(), scope.chatId(), id);
        if (draft == null) throw error("DRAFT_NOT_FOUND", "未找到当前会话可访问的草稿。", 404);
        return draft;
    }

    private Draft expire(Scope scope, Draft draft) {
        if (draft.status() == DraftStatus.DRAFT && !clock.instant().isBefore(draft.expiresAt())) {
            return transition(scope, draft, DraftStatus.EXPIRED, null);
        }
        return draft;
    }

    private Draft transition(Scope scope, Draft draft, DraftStatus status, String ticketId) {
        Draft updated = draft.withStatus(status, ticketId);
        if (store.updateDraft(scope.customerId(), scope.chatId(), updated) != 1) {
            throw new IllegalStateException("Draft state update did not affect one row");
        }
        event(scope, updated, draft.status().name(), "DRAFT_" + status.name());
        return updated;
    }

    private void event(Scope scope, Draft draft, String previous, String type) {
        store.insertEvent(UUID.randomUUID().toString(), scope.customerId(), scope.chatId(), draft.draftId(),
                draft.ticketId(), type, previous, draft.status().name(), Instant.ofEpochMilli(clock.millis()));
    }

    private void requirePending(Draft draft) {
        if (draft.status() != DraftStatus.DRAFT) throw error("DRAFT_" + draft.status(), "草稿已过期、取消、替换或提交，请查看最新状态。", 409);
    }

    private record Scope(String customerId, String chatId) {}

    // 预期业务拒绝时允许提交刚标记的 EXPIRED 状态；SQL/系统异常仍回滚整个事务。
    private static TicketException error(String code, String message, int status) {
        return new TicketException(code, message, status);
    }

    public static final class TicketException extends RuntimeException {
        private final String code;
        private final int status;
        TicketException(String code, String message, int status) { super(message); this.code = code; this.status = status; }
        public String code() { return code; }
        public int status() { return status; }
    }
}
