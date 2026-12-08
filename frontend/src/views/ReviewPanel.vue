<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { v4 as uuidv4 } from "uuid";
import { ApiError } from "@/api/service/http";
import { getSupportDetail, transition, allowedActions, actionLabel, statusLabel, type Action, type Command, type Detail } from "@/api/service/workflow";
import TicketHistory from "@/views/TicketHistory.vue";
const props=defineProps<{ticketId:string}>();
const emit=defineEmits<{(event:"changed"):void}>();
const detail=ref<Detail|null>(null),loading=ref(false),posting=ref(false),error=ref(""),success=ref(""),note=ref("");
const pending=ref<Command|null>(null);
const actions=computed(()=>detail.value ? allowedActions[detail.value.ticket.status] : []);
const validNote=computed(()=>note.value.trim().length>=5 && note.value.trim().length<=1000);
async function load(){
  if(loading.value || posting.value) return;
  loading.value=true;error.value="";
  try{detail.value=await getSupportDetail(props.ticketId);}
  catch(e){detail.value=null;error.value=e instanceof Error ? e.message : "工单加载失败";}
  finally{loading.value=false;}
}
function choose(action:Action){
  if(!detail.value || !validNote.value || posting.value || loading.value || !actions.value.includes(action)) return;
  pending.value={action,note:note.value.trim(),expectedVersion:detail.value.ticket.version,requestId:uuidv4()};error.value="";success.value="";
}
async function submit(){
  if(posting.value || !pending.value) return;
  posting.value=true;error.value="";
  try{
    detail.value=await transition(props.ticketId,pending.value);
    pending.value=null;note.value="";success.value="操作已保存，请查看最新状态和处理记录。";emit("changed");
  }catch(e){
    error.value=e instanceof Error ? e.message : "操作结果未确认，请重试同一操作";
    if(e instanceof ApiError && e.status===409){
      pending.value=null;
      try{detail.value=await getSupportDetail(props.ticketId);}catch{detail.value=null;}
    }
    // 网络故障保留同一个请求编号和完整操作快照，重试不会重复审核。
  }finally{posting.value=false;}
}
onMounted(load);
</script>
<template>
  <section class="review-panel">
    <div class="heading"><h3>工单详情与处理</h3><a-button :disabled="posting || !!pending" :loading="loading" @click="load">刷新详情</a-button></div>
    <a-alert v-if="error" type="error" show-icon :message="error" />
    <a-alert v-if="success" type="success" show-icon :message="success" />
    <a-spin :spinning="loading">
      <template v-if="detail">
        <p><strong>{{detail.ticket.orderId}} · {{detail.ticket.productName}}</strong> <a-tag>{{statusLabel[detail.ticket.status]}}</a-tag></p>
        <p>申请人：{{detail.ticket.customerId}} · 类型：{{({RETURN:'无理由退货',EXCHANGE:'质量问题换货',REPAIR:'维修'} as Record<string,string>)[detail.ticket.serviceType]}}</p>
        <p class="note">申请描述：{{detail.ticket.problemDescription}}</p>
        <p class="note">规则提示：{{detail.ticket.policyNote}}</p>
        <template v-if="actions.length">
          <label for="review-note">审核或处理说明（用户可见，5～1000 字）</label>
          <a-textarea id="review-note" v-model:value="note" :rows="3" :maxlength="1000" :disabled="posting || !!pending" placeholder="说明审核依据、驳回原因或实际处理结果" />
          <div class="actions"><a-button v-for="action in actions" :key="action" :danger="action==='REJECT'" :type="action==='REJECT' ? 'default':'primary'" :disabled="!validNote || posting || loading || !!pending" @click="choose(action)">{{actionLabel[action]}}</a-button></div>
        </template>
        <p v-else>该工单已结束，不能继续修改状态。</p>
        <TicketHistory :detail="detail" />
      </template>
    </a-spin>
    <a-modal :open="!!pending" title="确认工单操作" ok-text="确认保存" cancel-text="返回修改" :confirm-loading="posting" :closable="!posting" :mask-closable="false" :keyboard="!posting" :cancel-button-props="{disabled:posting}" @ok="submit" @cancel="pending=null">
      <template v-if="pending">
        <p>工单：{{ticketId}}</p><p>操作：{{actionLabel[pending.action]}}</p><p class="note">{{pending.note}}</p>
        <p>确认后会保存记录并向用户展示说明，不会触发实际支付操作。</p>
        <a-alert v-if="error" type="error" :message="error" />
      </template>
    </a-modal>
  </section>
</template>
<style scoped>.review-panel{padding:20px 0;overflow-wrap:anywhere}.heading{display:flex;align-items:center;justify-content:space-between}.note{white-space:pre-wrap}.actions{display:flex;gap:12px;margin:16px 0}label{display:block;margin:12px 0}</style>
