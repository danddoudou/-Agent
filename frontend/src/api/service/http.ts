export interface CurrentUser { userId: string; username: string; displayName: string; role: "CUSTOMER" | "SUPPORT" }
export class ApiError extends Error {
  constructor(public status: number, message: string, public code="REQUEST_FAILED",public traceId="") {
    super(traceId ? `${message}（查询编号：${traceId}）` : message);
  }
}

async function checked(response: Response, notify = true): Promise<Response> {
  if (response.ok) return response;
  if (response.status === 401 && notify) window.dispatchEvent(new Event("auth-expired"));
  let message = `请求失败（${response.status}）`;
  let code="REQUEST_FAILED",traceId=response.headers.get("X-Request-Id") || "";
  try { const error=await response.json(); message=error.message || message;code=error.code || code;traceId=error.traceId || traceId; } catch { /* Empty gateway error. */ }
  throw new ApiError(response.status, message,code,traceId);
}

export async function apiFetch(url: string, init: RequestInit = {}, notify = true): Promise<Response> {
  try {
  const headers = new Headers(init.headers);
  if (!["GET", "HEAD", "OPTIONS"].includes((init.method || "GET").toUpperCase())) {
    // 每次写操作读取当前 Session 的 token，登录轮换 Session 后不会使用旧 token。
    const csrf = await checked(await fetch("/api/auth/csrf", { credentials: "same-origin", signal: init.signal }), notify);
    const token = await csrf.json();
    headers.set(token.headerName, token.token);
  }
  return await checked(await fetch(url, { ...init, credentials: "same-origin", headers }), notify);
  } catch(error) {
    if(error instanceof ApiError || init.signal?.aborted) throw error;
    throw new ApiError(0,"网络连接失败，请刷新并核对操作结果，避免重复提交。","NETWORK_ERROR");
  }
}
export async function request<T>(url: string, body?: object): Promise<T> {
  const response = await apiFetch(url, body === undefined ? {} : {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body),
  });
  return response.json();
}
export const me = async (): Promise<CurrentUser> => (await apiFetch("/api/auth/me", {}, false)).json();
export async function login(username: string, password: string): Promise<CurrentUser> {
  await apiFetch("/api/auth/login", { method: "POST", body: new URLSearchParams({ username, password }) }, false);
  return me();
}
export async function logout() { await apiFetch("/api/auth/logout", { method: "POST" }); }

export interface ChatSession { chatId: string; createdAt: string }
export const listSessions = () => request<ChatSession[]>("/api/chat-sessions");
export const createSession = () => request<ChatSession>("/api/chat-sessions", {});

// SSE 文本可能跨网络包和 UTF-8 字符边界；只解析完整事件，不 trim 模型文本。
export async function streamChat(chatId: string, userMessage: string, signal: AbortSignal, append: (text: string) => void) {
  const response = await apiFetch("/api/assistant/chat", {
    method: "POST", headers: { "Content-Type": "application/json", Accept: "text/event-stream" },
    body: JSON.stringify({ chatId, userMessage }), signal,
  });
  if (!response.body) throw new Error("浏览器未收到回复流，请重试");
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "", finished=false, traceId=response.headers.get("X-Request-Id") || "";
  function consume() {
    let match: RegExpExecArray | null;
    while ((match = /\r?\n\r?\n/.exec(buffer))) {
      const event = buffer.slice(0, match.index);
      buffer = buffer.slice(match.index + match[0].length);
      if(finished) continue;
      const name=event.split(/\r?\n/).find(line=>line.startsWith("event:"))?.slice(6).trim();
      const data = event.split(/\r?\n/).filter(line => line.startsWith("data:"))
        .map(line => line.slice(5).replace(/^ /, "")).join("\n");
      if(!data) continue; // SSE comments/heartbeats do not constitute completion.
      let payload;
      try { payload=JSON.parse(data); } catch { throw new ApiError(502,"回复格式异常，内容未完整接收。","STREAM_PROTOCOL_ERROR",traceId); }
      if(!payload || typeof payload!=="object") throw new ApiError(502,"回复格式异常，内容未完整接收。","STREAM_PROTOCOL_ERROR",traceId);
      if(name==="start") traceId=payload.traceId || traceId;
      else if(name==="delta" && typeof payload.text==="string") append(payload.text);
      else if(name==="done") finished=true;
      else if(name==="error") throw new ApiError(502,payload.message || "回复未完成，请核对草稿状态。",payload.code,payload.traceId || traceId);
      else throw new ApiError(502,"回复格式异常，内容未完整接收。","STREAM_PROTOCOL_ERROR",traceId);
    }
  }
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) { buffer += decoder.decode(); consume(); break; }
      buffer += decoder.decode(value, { stream: true }); consume();
      if(finished) break;
      if(buffer.length>1024*1024) throw new ApiError(502,"回复数据异常，请稍后重试。","STREAM_PROTOCOL_ERROR",traceId);
    }
    if(!finished) throw new ApiError(502,"连接提前结束，回复未完成。请先核对草稿状态再重试。","STREAM_INTERRUPTED",traceId);
  } catch(error) {
    if(error instanceof ApiError || signal.aborted) throw error;
    throw new ApiError(502,"连接中断，回复未完成。请先核对草稿状态再重试。","STREAM_INTERRUPTED",traceId);
  } finally { await reader.cancel().catch(()=>{});reader.releaseLock(); }
}
