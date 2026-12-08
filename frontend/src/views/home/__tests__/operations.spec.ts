import {mount,flushPromises} from "@vue/test-utils";
import {afterEach,describe,it,expect,vi} from "vitest";
import OperationsPanel from "@/views/OperationsPanel.vue";
const apiFetch=vi.hoisted(()=>vi.fn());
vi.mock("@/api/service/http",()=>({apiFetch}));
const snapshot={windowCompleted:10,windowFailed:3,windowTimeouts:2,errorRate:0.3,activeChats:1,meanChatMs:200,firstTokenMs:100,databaseActive:2,databaseMax:10,databasePending:0,heapUsedBytes:1048576,alerts:[{code:"CHAT_ERROR_RATE",message:"聊天失败率告警"}],sampledAt:"2026-11-30T00:00:00Z"};
const options={global:{stubs:{"a-card":{template:'<div><slot/><slot name="extra"/></div>'},"a-button":{template:'<button @click="$emit(\'click\')"><slot/></button>'},"a-alert":{props:["message","description"],template:'<div>{{message}} {{description}}</div>'}}}};
afterEach(()=>{vi.useRealTimers();apiFetch.mockReset();});
describe("客服运行面板",()=>{
  it("显示告警和采样，离开页面后停止轮询",async()=>{
    vi.useFakeTimers();apiFetch.mockResolvedValue({json:async()=>snapshot});
    const wrapper=mount(OperationsPanel,options);await flushPromises();
    expect(wrapper.text()).toContain("聊天失败率告警");expect(wrapper.text()).toContain("30.0%");
    await vi.advanceTimersByTimeAsync(10000);await flushPromises();expect(apiFetch).toHaveBeenCalledTimes(2);
    const signal=apiFetch.mock.calls[1][1].signal;wrapper.unmount();expect(signal.aborted).toBe(true);
    await vi.advanceTimersByTimeAsync(10000);expect(apiFetch).toHaveBeenCalledTimes(2);
  });
  it("后续采样失败时标记旧数据，不能显示当前正常",async()=>{
    vi.useFakeTimers();apiFetch.mockResolvedValueOnce({json:async()=>({...snapshot,alerts:[]})}).mockRejectedValueOnce(new Error("指标连接中断"));
    const wrapper=mount(OperationsPanel,options);await flushPromises();await vi.advanceTimersByTimeAsync(10000);await flushPromises();
    expect(wrapper.text()).toContain("上次成功采样");expect(wrapper.text()).not.toContain("当前未触发");wrapper.unmount();
  });
});
