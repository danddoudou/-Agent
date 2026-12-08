<script setup lang="ts">
import { onMounted,onUnmounted,ref } from "vue";
import { apiFetch } from "@/api/service/http";
interface Snapshot {windowCompleted:number;windowFailed:number;windowTimeouts:number;errorRate:number;activeChats:number;meanChatMs:number;firstTokenMs:number;databaseActive:number;databaseMax:number;databasePending:number;heapUsedBytes:number;alerts:{code:string;message:string}[];sampledAt:string}
const snapshot=ref<Snapshot|null>(null),error=ref(""),loading=ref(false);
let timer:ReturnType<typeof setTimeout>|undefined,controller:AbortController|undefined,disposed=false;
async function refresh(){
  if(loading.value || disposed) return;
  if(timer) clearTimeout(timer);
  loading.value=true;controller=new AbortController();
  try {
    const response=await apiFetch("/api/support/operations",{signal:controller.signal});
    const value=await response.json();if(!disposed){snapshot.value=value;error.value="";}
  } catch(e){if(!disposed) error.value=e instanceof Error ? e.message : "指标暂不可用";}
  finally {loading.value=false;if(!disposed) timer=setTimeout(refresh,10000);}
}
onMounted(refresh);
onUnmounted(()=>{disposed=true;if(timer) clearTimeout(timer);controller?.abort();});
</script>
<template>
  <a-card title="服务运行情况" class="operations-panel">
    <template #extra><a-button @click="refresh" :loading="loading">刷新指标</a-button></template>
    <p>每 10 秒刷新。统计仅覆盖当前服务进程；重启后重置，不代表线上性能测试结果。</p>
    <a-alert v-if="error" type="error" show-icon :message="error" description="下方为上次成功采样，不能代表当前服务状态。" />
    <template v-if="snapshot">
      <a-alert v-for="alert in snapshot.alerts" :key="alert.code" type="warning" show-icon :message="alert.message" />
      <p v-if="!error && !snapshot.alerts.length">当前未触发已配置的告警阈值。</p>
      <dl>
        <div><dt>近五个分钟桶内已结束聊天</dt><dd>{{snapshot.windowCompleted}}</dd></div>
        <div><dt>失败 / 超时</dt><dd>{{snapshot.windowFailed}} / {{snapshot.windowTimeouts}}</dd></div>
        <div><dt>失败率</dt><dd>{{(snapshot.errorRate*100).toFixed(1)}}%</dd></div>
        <div><dt>正在回复</dt><dd>{{snapshot.activeChats}}</dd></div>
        <div><dt>聊天平均耗时（启动以来）</dt><dd>{{snapshot.meanChatMs.toFixed(0)}} ms</dd></div>
        <div><dt>模型首段平均等待（启动以来）</dt><dd>{{snapshot.firstTokenMs.toFixed(0)}} ms</dd></div>
        <div><dt>数据库连接 使用 / 上限 / 等待</dt><dd>{{snapshot.databaseActive}} / {{snapshot.databaseMax}} / {{snapshot.databasePending}}</dd></div>
        <div><dt>JVM 堆使用量</dt><dd>{{(snapshot.heapUsedBytes/1024/1024).toFixed(1)}} MB</dd></div>
      </dl>
      <small>采样时间：{{snapshot.sampledAt}}；失败包含超时，不包含主动取消。</small>
    </template>
  </a-card>
</template>
<style scoped>
.operations-panel{margin:24px}dl{display:grid;grid-template-columns:repeat(auto-fit,minmax(230px,1fr));gap:16px}dt{color:#555}dd{margin:6px 0;font-size:21px;font-weight:600}.ant-alert{margin-bottom:12px}
</style>
