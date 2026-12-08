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

package ai.spring.demo.ai.playground.data;

import java.time.Instant;
import java.util.List;

/** 草稿和正式工单是两个不同对象；创建工单不代表审核通过或退款成功。 */
public final class TicketModels {
    private TicketModels() {}

    public enum ServiceType { RETURN, EXCHANGE, REPAIR }
    public enum DraftStatus { DRAFT, SUBMITTED, CANCELLED, REPLACED, EXPIRED }

    public record Draft(String draftId, String orderId, String productName, ServiceType serviceType,
            String problemDescription, String policyNote, DraftStatus status,
            Instant createdAt, Instant expiresAt, String ticketId) {
        public Draft withStatus(DraftStatus next, String newTicketId) {
            return new Draft(draftId, orderId, productName, serviceType, problemDescription,
                    policyNote, next, createdAt, expiresAt, newTicketId);
        }
    }

    public record Ticket(String ticketId, String draftId, String orderId, String productName,
            ServiceType serviceType, String problemDescription, String policyNote,
            String status, Instant createdAt, String reviewNote) {}

    public record Workspace(Draft draft, List<Ticket> tickets) {}
}
