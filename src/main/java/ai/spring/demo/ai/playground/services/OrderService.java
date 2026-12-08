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
import ai.spring.demo.ai.playground.persistence.OrderMapper;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Optional;

/** 从 MySQL 读取订单；演示订单只由 Flyway 首次迁移写入，不随应用重启刷新日期。 */
@Service
public class OrderService {
    private final OrderMapper mapper;
    public OrderService(OrderMapper mapper) { this.mapper = mapper; }

    public List<Order> getOrdersForCustomer(String customerId) { return mapper.findByCustomer(customerId); }

    public Optional<Order> findOrderForCustomer(String orderId, String customerId) {
        if (customerId == null || customerId.isBlank() || orderId == null) return Optional.empty();
        return mapper.findOwned(orderId, customerId);
    }

    /** 仅由已有事务的工单流程调用，锁住订单行直到该次业务写入完成。 */
    public Optional<Order> lockOrderForCustomer(String orderId, String customerId) {
        if (customerId == null || customerId.isBlank() || orderId == null) return Optional.empty();
        return mapper.lockOwned(orderId, customerId);
    }
}
