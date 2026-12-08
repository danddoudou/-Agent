<template>
  <div class="__container_home_index">
    <a-row class="row" :gutter="[10, 10]">
      <a-col :span="8">
        <a-card class="card chat">
          <template #title>
            <label style="font-size: 25px">安心售后助手</label>
          </template>
          <div class="flex-grow">
            <a-card class="chat-body">
              <MessageList :list="messageInfo.list"></MessageList>
              <div
                id="chat-body-id"
                style="height: 5px; margin-top: 20px"
              ></div>
            </a-card>
          </div>
          <a-alert v-if="chatError" type="error" :message="chatError" show-icon>
            <template v-if="!chatId" #action><a-button size="small" @click="loadSession">重试</a-button></template>
          </a-alert>
          <a-row class="footer" :gutter="10">
            <a-col :span="20">
              <a-input
                @keydown.enter="forHelp"
                v-model:value="question"
                placeholder="输入订单号或售后问题"
              ></a-input>
            </a-col>
            <a-col :span="4">
              <a-button @click="forHelp" :disabled="lock || !chatId" type="primary"
                >发送</a-button
              >
              <a-button v-if="lock" danger @click="streamController?.abort()">停止回复</a-button>
            </a-col>
          </a-row>
        </a-card>
      </a-col>
      <a-col :span="16" class="workspace-column">
        <a-card class="card">
          <template #title>
            <label style="font-size: 25px">模拟商品订单</label>
          </template>
          <a-alert class="order-notice" type="info" show-icon
            :message="`当前用户 ${user.displayName} · 仅显示你的订单`"
            description="可在聊天中输入下表的订单号查询详情。可申请生成售后草稿，核对后点击确认创建工单；不会直接退款。"
          />
          <a-alert v-if="orderError" type="error" :message="orderError" show-icon>
            <template #action><a-button size="small" @click="loadOrders">重试</a-button></template>
          </a-alert>
          <a-table
            row-key="orderId"
            :data-source="orderInfo.dataSource"
            :columns="orderInfo.columns"
            :loading="ordersLoading"
            :pagination="false"
            :scroll="{ x: 860 }"
            :locale="{ emptyText: orderError ? '加载失败，请重试' : '暂无订单' }"
          >
            <template #bodyCell="{ column, text }">
              <template v-if="column.dataIndex === 'status'">
                <a-tag :color="text === 'RECEIVED' ? 'green' : 'blue'">
                  {{ text === 'RECEIVED' ? '已签收' : '已发货' }}
                </a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'customized'">
                {{ text ? '定制商品' : '普通现货' }}
              </template>
              <template v-else-if="column.dataIndex === 'receivedDate'">
                {{ text || '尚未签收' }}
              </template>
            </template>
          </a-table>
          <TicketPanel v-if="chatId" :key="chatId" ref="ticketPanel" :chat-id="chatId" :busy="lock" />
        </a-card>
      </a-col>
    </a-row>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, reactive, ref } from "vue";
import { getOrders, type Order } from "@/api/service/order";
import TicketPanel from "@/views/home/TicketPanel.vue";
import MessageList from "@/views/home/MessageList.vue";
import type { MessageItem } from "@/types/message";
import { listSessions, createSession, streamChat, type CurrentUser } from "@/api/service/http";
const props = defineProps<{user: CurrentUser}>();
import { message } from "ant-design-vue";

const messageInfo: { cur: MessageItem | null; list: MessageItem[] } = reactive({
  cur: null,
  list: [
    {
      role: "assistant",
      content: "你好！我可以查询你在本演示中的商品订单，并解答退货、换货、维修等模拟售后规则。请使用右侧列表中自己的订单号。也可以申请生成售后草稿，核对后在页面确认创建工单，当前不执行退款。",
    },
  ],
});
const orderInfo = reactive({
  dataSource: [] as Order[],
  columns: [
    { title: "订单号", dataIndex: "orderId", key: "orderId", width: 100 },
    { title: "商品名称", dataIndex: "productName", key: "productName", width: 160 },
    { title: "商品类型", dataIndex: "customized", key: "customized", width: 110 },
    { title: "购买日期", dataIndex: "purchaseDate", key: "purchaseDate", width: 130 },
    { title: "签收日期", dataIndex: "receivedDate", key: "receivedDate", width: 130 },
    { title: "订单状态", dataIndex: "status", key: "status", width: 110 },
  ],
});
const ordersLoading = ref(false);
const orderError = ref("");
const question = ref("");
let scrollItem: any = null;

function scrollBottom() {
  scrollItem?.scrollIntoView({ behavior: "smooth", block: "end" });
}

function addMessage(role: "user" | "assistant", content: string) {
  let cur = {
    role,
    content,
  };
  messageInfo.cur = cur;
  messageInfo.list.push(cur);
  nextTick(() => {
    scrollBottom();
  });
}

const lock = ref(false);
function appendMessage(content: string) {
  if (messageInfo.cur) {
    messageInfo.cur.content += content;
  }
  scrollBottom();
}

const chatId=ref("");
const chatError=ref("");
const ticketPanel = ref<InstanceType<typeof TicketPanel> | null>(null);
let streamController: AbortController | null=null;
let disposed=false;
async function loadSession() {
  chatError.value="";
  try {
    const sessions=await listSessions();
    const key="after-sales-chat-id:"+props.user.userId;
    const stored=sessionStorage.getItem(key);
    const chosen=sessions.find(s=>s.chatId===stored) || sessions[0] || await createSession();
    if(disposed) return;
    chatId.value=chosen.chatId; sessionStorage.setItem(key,chosen.chatId);
  } catch(e) { if(!disposed) chatError.value=e instanceof Error ? e.message : "会话加载失败"; }
}
async function forHelp() {
  if(lock.value || !chatId.value) return;
  const text=question.value.trim();
  if(!text) return;
  if(text.length>4000) { message.warn("消息不能超过 4000 字符"); return; }
  lock.value=true; chatError.value="";
  addMessage("user",text); question.value=""; addMessage("assistant","");
  streamController=new AbortController();
  try { await streamChat(chatId.value,text,streamController.signal,appendMessage); }
  catch(e) { if(!disposed) chatError.value=streamController?.signal.aborted ? "已停止接收回复。已生成的草稿或已提交的工单不会撤销，请核对右侧状态。" : e instanceof Error ? e.message : "回复失败，请重试"; }
  finally { lock.value=false; if(!disposed) ticketPanel.value?.reload(); }
}
onUnmounted(()=>{ disposed=true; streamController?.abort(); });

async function loadOrders() {
  ordersLoading.value = true;
  orderError.value = "";
  try {
    orderInfo.dataSource = await getOrders();
  } catch (error) {
    orderInfo.dataSource = [];
    orderError.value = error instanceof Error ? error.message : "订单加载失败，请重试";
  } finally {
    ordersLoading.value = false;
  }
}

onMounted(() => {
  scrollItem = document.getElementById("chat-body-id");
  loadOrders();
  loadSession();
});
</script>
<style lang="less" scoped>
.__container_home_index {
  height: calc(100vh - 64px);
  max-height: calc(100vh - 64px);
  overflow: auto;
  padding-top: 2px;

  .order-notice {
    margin-bottom: 12px;
  }

  .workspace-column {
    max-height: calc(100vh - 64px);
    overflow-y: auto;
  }

  .workspace-column :deep(.ant-card-body) {
    height: auto;
    min-height: calc(100vh - 100px);
  }

  .row {
    height: 100%;
  }

  .card {
    height: 100%;
  }

  :deep(.ant-card-body) {
    height: calc(100vh - 180px);
    display: flex;
    flex-direction: column;
    padding: 5px;
    border-radius: 0;

    .chat-body {
      border: none;
      height: calc(100% - 80px);
      overflow: auto;
      background: #f4f5f7;
    }
  }

  .flex-grow {
    flex-grow: 1; /* 让其他元素占据剩余空间 */
  }

  .footer {
    width: 100%;
  }
}
</style>
