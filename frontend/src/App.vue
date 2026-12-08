<script setup lang="ts">
import { onMounted, onUnmounted, ref } from "vue";
import zhCN from "ant-design-vue/es/locale/zh_CN";
import { PRIMARY_COLOR } from "@/base/constants";
import Home from "@/views/home/index.vue";
import Support from "@/views/Support.vue";
import { me, login, logout, ApiError, type CurrentUser } from "@/api/service/http";

const user=ref<CurrentUser | null>(null);
const checking=ref(true), busy=ref(false), username=ref(""), password=ref(""), error=ref("");
function expired() { user.value=null; password.value=""; error.value="登录已失效，请重新登录。"; }
onMounted(async () => {
  window.addEventListener("auth-expired",expired);
  try { user.value=await me(); }
  catch (e) { if (!(e instanceof ApiError && e.status===401)) error.value="服务连接失败，请确认后端已启动后重试登录。"; }
  finally { checking.value=false; }
});
onUnmounted(() => window.removeEventListener("auth-expired",expired));
async function submit() {
  if(busy.value || !username.value.trim() || !password.value) return;
  busy.value=true; error.value="";
  try { user.value=await login(username.value.trim(),password.value); }
  catch(e) { error.value=e instanceof Error ? e.message : "登录失败"; }
  finally { password.value=""; busy.value=false; }
}
async function signOut() {
  if(busy.value) return;
  busy.value=true; error.value="";
  try { await logout(); user.value=null; }
  catch(e) { error.value=e instanceof Error ? e.message : "退出失败，请重试"; }
  finally { busy.value=false; }
}
</script>
<template>
  <a-config-provider :locale="zhCN" :theme="{ token:{ colorPrimary:PRIMARY_COLOR } }">
    <div v-if="checking" class="login-shell"><a-spin tip="正在检查登录状态" /></div>
    <main v-else-if="!user" class="login-shell">
      <a-card title="安心售后 · 登录" class="login-card">
        <p>登录后查看自己的订单、准备售后申请并确认创建工单。</p>
        <a-alert v-if="error" type="error" show-icon :message="error" class="auth-error" />
        <a-form layout="vertical" :model="{ username, password }" @finish="submit">
          <a-form-item label="用户名"><a-input v-model:value="username" autocomplete="username" :maxlength="64" /></a-form-item>
          <a-form-item label="密码"><a-input-password v-model:value="password" autocomplete="current-password" /></a-form-item>
          <a-button type="primary" html-type="submit" block :loading="busy" :disabled="!username.trim() || !password">登录</a-button>
        </a-form>
      </a-card>
    </main>
    <template v-else>
      <header class="account-bar">
        <strong>安心售后</strong>
        <span>{{ user.displayName }}（{{ user.username }}） · {{ user.role==='SUPPORT' ? '客服' : '用户' }}</span>
        <a-button :loading="busy" @click="signOut">退出登录</a-button>
      </header>
      <a-alert v-if="error" type="error" show-icon :message="error" />
      <Home v-if="user.role==='CUSTOMER'" :key="user.userId" :user="user" />
      <Support v-else :key="user.userId" />
    </template>
  </a-config-provider>
</template>
<style scoped>
.login-shell{min-height:100vh;display:flex;align-items:center;justify-content:center;background:#f4f6f8;padding:24px}
.login-card{width:420px;max-width:100%}.auth-error{margin-bottom:18px}
.account-bar{display:flex;gap:24px;align-items:center;padding:12px 24px;background:white;border-bottom:1px solid #eee}
.account-bar span{flex:1}
</style>
