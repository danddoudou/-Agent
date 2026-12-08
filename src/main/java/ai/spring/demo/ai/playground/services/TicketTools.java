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

import ai.spring.demo.ai.playground.data.TicketModels.*;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 模型仅能准备草稿、读取状态，不能确认或创建正式工单。 */
@Component
public class TicketTools {
    public static final String CHAT_ID_CONTEXT_KEY = "chatId";
    private final TicketService service;
    public TicketTools(TicketService service) { this.service = service; }

    @Tool(description = "用户明确申请售后且已提供订单号、售后类型、问题描述后生成待确认工单草稿。"
            + "必须先查订单；缺少信息先询问，不能编造故障或商品状态。重复相同内容返回原草稿，修改内容替换旧草稿。"
            + "仅生成草稿，不创建工单；成功后请用户核对页面草稿并点击确认创建工单。")
    public DraftResult prepareTicketDraft(
            @ToolParam(description = "用户提供的订单号，如 O1001") String orderId,
            @ToolParam(description = "RETURN=无理由退货，EXCHANGE=质量问题换货，REPAIR=维修") String serviceType,
            @ToolParam(description = "仅整理用户实际提供的问题或申请原因，5至1000字；不要补充未说过的事实") String problemDescription,
            ToolContext context) {
        try {
            Draft draft = service.prepare(value(context, OrderTools.CUSTOMER_ID_CONTEXT_KEY),
                    value(context, CHAT_ID_CONTEXT_KEY), orderId, serviceType, problemDescription);
            return new DraftResult("DRAFT_READY", "草稿尚未提交，请核对页面内容并点击“确认创建工单”。", draft);
        } catch (TicketService.TicketException exception) {
            return new DraftResult(exception.code(), exception.getMessage(), null);
        }
    }

    @Tool(description = "读取当前会话的工单草稿和已创建的正式工单，用于确认草稿是否存在、取消或过期以及工单号和状态。"
            + "只有返回的 tickets 列表含记录，才能声称已创建工单。没有记录时不能编造工单号。此工具不提交申请。")
    public WorkspaceResult getTicketWorkspace(ToolContext context) {
        try {
            return new WorkspaceResult("SUCCESS", "已读取当前会话记录。", service.workspace(
                    value(context, OrderTools.CUSTOMER_ID_CONTEXT_KEY), value(context, CHAT_ID_CONTEXT_KEY)));
        } catch (TicketService.TicketException exception) {
            return new WorkspaceResult(exception.code(), exception.getMessage(), null);
        }
    }

    private String value(ToolContext context, String key) {
        Object value = context == null ? null : context.getContext().get(key);
        return value instanceof String text ? text : null;
    }
    public record DraftResult(String code, String message, Draft draft) {}
    public record WorkspaceResult(String code, String message, Workspace workspace) {}
}
