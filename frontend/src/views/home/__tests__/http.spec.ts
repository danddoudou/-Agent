import { afterEach, describe, expect, it, vi } from "vitest";
import { request, streamChat, login } from "@/api/service/http";
const csrf=()=>new Response(JSON.stringify({headerName:"X-CSRF-TOKEN",token:"masked-token"}),{status:200});
afterEach(()=>vi.unstubAllGlobals());
describe("HTTP 安全请求",()=>{
  it("写操作先获取 CSRF，再携带当前 Session token 提交",async()=>{
    const fetchMock=vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response('{"ok":true}'));
    vi.stubGlobal("fetch",fetchMock);
    await request("/api/tickets/drafts/D-test/confirm",{chatId:"chat",confirmed:true});
    expect(fetchMock.mock.calls[0][0]).toBe("/api/auth/csrf");
    const [url,options]=fetchMock.mock.calls[1];
    expect(url).toContain("/confirm");expect(options.method).toBe("POST");
    expect(options.headers.get("X-CSRF-TOKEN")).toBe("masked-token");
    expect(options.credentials).toBe("same-origin");
  });
  it("401 通知登录外壳，而登录错误不误报 Session 失效",async()=>{
    const listener=vi.fn();window.addEventListener("auth-expired",listener);
    vi.stubGlobal("fetch",vi.fn().mockResolvedValue(new Response('{"message":"请先登录"}',{status:401})));
    await expect(request("/api/orders")).rejects.toThrow("请先登录");expect(listener).toHaveBeenCalledOnce();
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response('{"message":"用户名或密码错误"}',{status:401})));
    await expect(login("alice","wrong")).rejects.toThrow("用户名或密码错误");
    expect(listener).toHaveBeenCalledOnce();window.removeEventListener("auth-expired",listener);
  });
  it("POST 聊天解析跨包 UTF-8 与多行 SSE，并保留正文空格",async()=>{
    const bytes=new TextEncoder().encode('event:start\ndata:{"traceId":"trace-1"}\n\nevent:delta\ndata:{"text":"你好"}\n\nevent:delta\r\ndata:{"text":\r\ndata:" world\\nagain"}\r\n\r\nevent:done\ndata:{}\n\n');
    const body=new ReadableStream({start(controller){for(const byte of bytes) controller.enqueue(new Uint8Array([byte]));controller.close();}});
    const fetchMock=vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response(body));
    vi.stubGlobal("fetch",fetchMock);const append=vi.fn();
    await streamChat("owned-chat","hello",new AbortController().signal,append);
    expect(append.mock.calls.map(c=>c[0])).toEqual(["你好"," world\nagain"]);
    const [url,options]=fetchMock.mock.calls[1];expect(url).toBe("/api/assistant/chat");
    expect(JSON.parse(options.body)).toEqual({chatId:"owned-chat",userMessage:"hello"});
    expect(options.method).toBe("POST");
  });
  it("半截响应没有 done 时报告中断而不是成功",async()=>{
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response('event:start\ndata:{"traceId":"trace-2"}\n\nevent:delta\ndata:{"text":"半截"}\n\n')));
    const append=vi.fn();
    await expect(streamChat("chat","hello",new AbortController().signal,append)).rejects.toMatchObject({code:"STREAM_INTERRUPTED",traceId:"trace-2"});
    expect(append).toHaveBeenCalledWith("半截");
  });
  it("error 事件显示查询编号，不把错误 JSON 当模型正文",async()=>{
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response('event:error\ndata:{"code":"MODEL_IDLE_TIMEOUT","message":"回复超时","traceId":"trace-3"}\n\n')));
    const append=vi.fn();
    await expect(streamChat("chat","hello",new AbortController().signal,append)).rejects.toThrow("查询编号：trace-3");
    expect(append).not.toHaveBeenCalled();
  });
  it("拒绝错误 JSON 和旧的裸文本流",async()=>{
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(new Response('event:delta\ndata:not-json\n\n')));
    await expect(streamChat("chat","hello",new AbortController().signal,vi.fn())).rejects.toMatchObject({code:"STREAM_PROTOCOL_ERROR"});
  });
  it("HTTP 错误保留服务端错误码与查询编号",async()=>{
    vi.stubGlobal("fetch",vi.fn().mockResolvedValue(new Response('{"message":"数据暂不可用","code":"DATABASE_UNAVAILABLE","traceId":"trace-4"}',{status:503})));
    await expect(request("/api/orders")).rejects.toMatchObject({status:503,code:"DATABASE_UNAVAILABLE",traceId:"trace-4"});
  });
  it("读取失败会取消流并保留故障提示",async()=>{
    const cancel=vi.fn();let reads=0;
    const reader={read:vi.fn(async()=>{if(reads++===0)return {value:new TextEncoder().encode('event:delta\ndata:{"text":"partial"}\n\n'),done:false};throw new Error("socket reset");}),cancel,releaseLock:vi.fn()};
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce({ok:true,headers:new Headers(),body:{getReader:()=>reader}}));
    cancel.mockResolvedValue(undefined);
    await expect(streamChat("chat","hello",new AbortController().signal,vi.fn())).rejects.toMatchObject({code:"STREAM_INTERRUPTED"});
    expect(cancel).toHaveBeenCalledOnce();expect(reader.releaseLock).toHaveBeenCalledOnce();
  });
  it("网络失败不会自动重放业务请求",async()=>{
    const fetch=vi.fn().mockResolvedValueOnce(csrf()).mockRejectedValueOnce(new TypeError("Failed to fetch"));vi.stubGlobal("fetch",fetch);
    await expect(request("/api/tickets/drafts/D-test/confirm",{confirmed:true})).rejects.toMatchObject({code:"NETWORK_ERROR"});
    expect(fetch).toHaveBeenCalledTimes(2);
  });
  it("用户主动取消保留 AbortError 并释放流",async()=>{
    const controller=new AbortController();const cancel=vi.fn().mockResolvedValue(undefined);
    const reader={read:vi.fn(async()=>{controller.abort();throw new DOMException("Aborted","AbortError");}),cancel,releaseLock:vi.fn()};
    vi.stubGlobal("fetch",vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce({ok:true,headers:new Headers(),body:{getReader:()=>reader}}));
    await expect(streamChat("chat","hello",controller.signal,vi.fn())).rejects.toMatchObject({name:"AbortError"});
    expect(cancel).toHaveBeenCalledOnce();
  });
});
