<template>
  <section class="ticket-panel" aria-label="售后工单">
    <div class="panel-heading">
      <h2>售后工单</h2>
      <a-button size="small" :loading="loading" :disabled="posting || busy" @click="reload">刷新状态</a-button>
    </div>
    <p class="hint">先在聊天中申请售后，核对草稿后确认创建。草稿和工单已保存到 MySQL，重启后可恢复；草稿仍按原有效期计算。</p>
    <a-alert v-if="loadError" type="error" show-icon :message="loadError" />
    <a-alert v-if="actionError" type="error" show-icon :message="actionError" />
    <a-alert v-if="successMessage" type="success" show-icon :message="successMessage" />
    <p v-if="!workspace.draft && !loading && !loadError" class="hint">暂无草稿。可以说：帮我为 O1001 申请无理由退货，商品未使用、包装配件完整，不想要了。</p>
    <article v-if="workspace.draft" class="draft" data-testid="draft">
      <h3>工单草稿 <a-tag :color="workspace.draft.status === 'DRAFT' ? 'orange' : 'default'">{{ draftStatus[workspace.draft.status] }}</a-tag></h3>
      <dl>
        <dt>订单 / 商品</dt><dd>{{ workspace.draft.orderId }} / {{ workspace.draft.productName }}</dd>
        <dt>售后类型</dt><dd>{{ typeLabel[workspace.draft.serviceType] }}</dd>
        <dt>问题描述</dt><dd class="description">{{ workspace.draft.problemDescription }}</dd>
        <dt>规则提示</dt><dd>{{ workspace.draft.policyNote }}</dd>
        <dt>有效期至</dt><dd>{{ formatTime(workspace.draft.expiresAt) }}</dd>
      </dl>
      <p v-if="workspace.draft.status === 'DRAFT'" class="hint">请核对以上内容。修改请在聊天中说明，新草稿需要重新确认。创建仅登记待审核申请，不会直接退款或收费。</p>
      <div v-if="workspace.draft.status === 'DRAFT'" class="actions">
        <a-button type="primary" :loading="posting" :disabled="busy || loading || !!loadError || expired" @click="confirm">确认创建工单</a-button>
        <a-button :disabled="posting || busy || loading || !!loadError" @click="cancel">取消草稿</a-button>
      </div>
      <p v-if="workspace.draft.status === 'DRAFT' && expired" role="status">草稿已到期，请在聊天中重新生成。</p>
      <p v-if="workspace.draft.ticketId">已关联工单：<span class="identifier">{{ workspace.draft.ticketId }}</span></p>
    </article>
    <h3>本会话已创建工单（{{ workspace.tickets.length }}）</h3>
    <p v-if="!workspace.tickets.length" class="hint">尚未创建正式工单。</p>
    <article v-for="ticket in workspace.tickets" :key="ticket.ticketId" class="ticket" data-testid="ticket">
      <p><strong class="identifier">{{ ticket.ticketId }}</strong> <a-tag color="blue">{{ statusLabel[ticket.status] || ticket.status }}</a-tag></p>
      <p>{{ ticket.orderId }} · {{ ticket.productName }} · {{ typeLabel[ticket.serviceType] }}</p>
      <p class="description">{{ ticket.problemDescription }}</p>
      <p class="hint">{{ ticket.policyNote }}</p>
      <p v-if="ticket.reviewNote" class="description"><strong>最新处理说明：</strong>{{ ticket.reviewNote }}</p>
      <small>创建于 {{ formatTime(ticket.createdAt) }}</small>
      <a-button size="small" style="margin-left:12px" @click="viewHistory(ticket.ticketId)">查看处理记录</a-button>
    </article>
    <a-modal :open="historyOpen" title="工单处理记录" :footer="null" @cancel="historyOpen=false">
      <a-spin v-if="historyLoading" />
      <a-alert v-if="historyError" type="error" :message="historyError" />
      <TicketHistory v-if="historyDetail" :detail="historyDetail" />
    </a-modal>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from "vue";
import { cancelDraft, confirmDraft, getTicketWorkspace, type TicketWorkspace } from "@/api/service/ticket";

import { statusLabel, getOwnDetail, type Detail } from "@/api/service/workflow";
import TicketHistory from "@/views/TicketHistory.vue";
const historyOpen=ref(false),historyLoading=ref(false),historyError=ref("");
const historyDetail=ref<Detail|null>(null);
let historyRequest=0;
async function viewHistory(id:string) {
  const request=++historyRequest;
  historyOpen.value=true;historyLoading.value=true;historyError.value="";historyDetail.value=null;
  try {const detail=await getOwnDetail(id);if(request===historyRequest) historyDetail.value=detail;}
  catch(e){if(request===historyRequest) historyError.value=e instanceof Error ? e.message : "记录加载失败";}
  finally{if(request===historyRequest) historyLoading.value=false;}
}

const props = defineProps<{ chatId: string; busy: boolean }>();
const workspace = ref<TicketWorkspace>({ draft: null, tickets: [] });
const loading = ref(false);
const posting = ref(false);
const loadError = ref("");
const actionError = ref("");
const successMessage = ref("");
const now = ref(Date.now());
const expired = computed(() => !!workspace.value.draft && now.value >= Date.parse(workspace.value.draft.expiresAt));
const typeLabel = { RETURN: "无理由退货", EXCHANGE: "质量问题换货", REPAIR: "维修" };
const draftStatus = { DRAFT: "待确认", SUBMITTED: "已提交", CANCELLED: "已取消", REPLACED: "已替换", EXPIRED: "已过期" };
const formatTime = (value: string) => new Date(value).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false });
const errorMessage = (error: unknown) => error instanceof Error ? error.message : "请求失败，请刷新状态后重试";
let timer: ReturnType<typeof setInterval> | undefined;

async function reload() {
  if (loading.value) return;
  loading.value = true;
  loadError.value = "";
  try {
    workspace.value = await getTicketWorkspace(props.chatId);
    now.value = Date.now();
  } catch (error) {
    loadError.value = `工单状态加载失败：${errorMessage(error)}`;
  } finally {
    loading.value = false;
  }
}

async function confirm() {
  const draft = workspace.value.draft;
  if (!draft || draft.status !== "DRAFT" || posting.value || props.busy || loading.value || loadError.value || expired.value) return;
  posting.value = true;
  actionError.value = "";
  successMessage.value = "";
  try {
    const ticket = await confirmDraft(props.chatId, draft.draftId);
    workspace.value.draft = { ...draft, status: "SUBMITTED", ticketId: ticket.ticketId };
    if (!workspace.value.tickets.some(item => item.ticketId === ticket.ticketId)) workspace.value.tickets.unshift(ticket);
    successMessage.value = `工单已创建，状态为待审核：${ticket.ticketId}`;
  } catch (error) {
    actionError.value = `提交未确认：${errorMessage(error)}。请查看最新状态；重试同一草稿不会重复创建。`;
  } finally {
    await reload();
    posting.value = false;
  }
}

async function cancel() {
  const draft = workspace.value.draft;
  if (!draft || posting.value || props.busy || loading.value || loadError.value) return;
  posting.value = true;
  actionError.value = "";
  successMessage.value = "";
  try {
    workspace.value.draft = await cancelDraft(props.chatId, draft.draftId);
  } catch (error) {
    actionError.value = errorMessage(error);
  } finally {
    await reload();
    posting.value = false;
  }
}

defineExpose({ reload });
onMounted(() => {
  reload();
  timer = setInterval(() => { now.value = Date.now(); }, 1000);
});
onUnmounted(() => clearInterval(timer));
</script>

<style scoped>
.ticket-panel { margin-top: 24px; border-top: 1px solid #e5e7eb; padding: 20px 12px; }
.panel-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.hint { color: #657080; line-height: 1.7; }
.draft, .ticket { padding: 16px; margin: 12px 0; border: 1px solid #dce4ee; border-radius: 8px; background: #fafcff; }
dl { display: grid; grid-template-columns: 90px minmax(0, 1fr); gap: 10px 12px; }
dt { color: #657080; } dd { margin: 0; overflow-wrap: anywhere; }
.description { white-space: pre-wrap; overflow-wrap: anywhere; }
.identifier { overflow-wrap: anywhere; }
.actions { display: flex; flex-wrap: wrap; gap: 12px; }
</style>
