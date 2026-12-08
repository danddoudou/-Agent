<script setup lang="ts">
import { onMounted, ref, computed } from "vue";
import { request } from "@/api/service/http";
import { statusLabel, type TicketStatus } from "@/api/service/workflow";
import ReviewPanel from "@/views/ReviewPanel.vue";
import OperationsPanel from "@/views/OperationsPanel.vue";
interface Row {ticketId:string;customerId:string;orderId:string;serviceType:string;problemDescription:string;status:TicketStatus}
const rows=ref<Row[]>([]), loading=ref(false), error=ref(""),selected=ref(""),filter=ref<TicketStatus|"ALL">("ALL");
const visible=computed(()=>rows.value.filter(row=>filter.value==='ALL' || row.status===filter.value));
const columns=[{title:"工单号",dataIndex:"ticketId"},{title:"用户",dataIndex:"customerId"},{title:"订单号",dataIndex:"orderId"},
  {title:"申请类型",dataIndex:"serviceType"},{title:"问题描述",dataIndex:"problemDescription"},{title:"状态",dataIndex:"status"},{title:"操作",key:"actions"}];
const serviceNames:Record<string,string>={RETURN:"无理由退货",EXCHANGE:"质量问题换货",REPAIR:"维修"};
async function load(){loading.value=true;error.value="";try{rows.value=await request<Row[]>("/api/support/tickets");}
  catch(e){error.value=e instanceof Error ? e.message : "加载失败";}finally{loading.value=false;}}
onMounted(load);
</script>
<template>
  <a-card title="售后工单 · 客服工作台" style="margin:24px">
    <template #extra><a-button @click="load" :loading="loading">刷新列表</a-button></template>
    <a-alert type="info" show-icon message="先查看完整申请，再审核通过或驳回；通过后开始处理，处理结束后标记完成。此演示不执行实际退款或扣款。" style="margin-bottom:16px" />
    <a-alert v-if="error" type="error" :message="error" />
    <label>筛选最近 100 条工单： </label><a-select v-model:value="filter" style="width:150px;margin-bottom:16px" :options="[{value:'ALL',label:'全部状态'},...Object.entries(statusLabel).map(([value,label])=>({value,label}))]" />
    <a-table :data-source="visible" :columns="columns" row-key="ticketId" :loading="loading" :scroll="{x:1000}">
      <template #bodyCell="{column,text,record}">
        <template v-if="column.dataIndex==='serviceType'">{{serviceNames[text] || text}}</template>
        <template v-if="column.dataIndex==='status'">{{statusLabel[text as TicketStatus] || text}}</template>
        <a-button v-if="column.key==='actions'" @click="selected=record.ticketId">查看 / 处理</a-button>
      </template>
    </a-table>
    <ReviewPanel v-if="selected" :key="selected" :ticket-id="selected" @changed="load" />
  </a-card>
  <OperationsPanel />
</template>
