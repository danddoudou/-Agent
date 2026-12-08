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

package ai.spring.demo.ai.playground.client;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ai.spring.demo.ai.playground.data.Order;
import ai.spring.demo.ai.playground.services.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 页面读取订单的 HTTP 接口；尚未注册为大模型工具。 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public Mono<List<Order>> getOrders(java.security.Principal principal) {
        return Mono.fromCallable(() -> orderService.getOrdersForCustomer(principal.getName())).subscribeOn(Schedulers.boundedElastic());
    }
}
