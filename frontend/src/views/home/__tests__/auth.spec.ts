import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { mount, flushPromises } from "@vue/test-utils";
import Antd from "ant-design-vue";
import App from "@/App.vue";

const api=vi.hoisted(()=>({me:vi.fn(),login:vi.fn(),logout:vi.fn()}));
vi.mock("@/api/service/http",async original=>({...await original<object>(),...api}));
vi.mock("@/views/home/index.vue",()=>({default:{props:["user"],template:'<div data-test="customer">{{user.userId}}</div>'}}));
vi.mock("@/views/Support.vue",()=>({default:{template:'<div data-test="support">客服工单</div>'}}));
import { ApiError } from "@/api/service/http";
let wrapper:ReturnType<typeof mount>;
const alice={userId:"U1001",username:"alice",displayName:"A",role:"CUSTOMER"};
beforeEach(()=>{
  vi.clearAllMocks();api.me.mockRejectedValue(new ApiError(401,"请先登录"));
  vi.stubGlobal("matchMedia",vi.fn(()=>({matches:false,addListener(){},removeListener(){},addEventListener(){},removeEventListener(){}})));
});
afterEach(()=>{wrapper?.unmount();vi.unstubAllGlobals();});
async function render(){wrapper=mount(App,{global:{plugins:[Antd]}});await flushPromises();}
describe("登录和角色页面",()=>{
  it("未登录展示登录表单，成功后进入自己的工作台，退出后清空",async()=>{
    await render();expect(wrapper.find('[data-test="customer"]').exists()).toBe(false);
    await wrapper.find('input[autocomplete="username"]').setValue("alice");
    await wrapper.find('input[autocomplete="current-password"]').setValue("test-password");
    api.login.mockResolvedValue(alice);
    await wrapper.find("form").trigger("submit");await flushPromises();
    expect(api.login).toHaveBeenCalledWith("alice","test-password");
    expect(wrapper.find('[data-test="customer"]').text()).toBe("U1001");
    api.logout.mockResolvedValue(undefined);
    await wrapper.findAll("button").find(b=>b.text().includes("退出"))!.trigger("click");await flushPromises();
    expect(wrapper.find('[data-test="customer"]').exists()).toBe(false);
    expect((wrapper.find('input[autocomplete="current-password"]').element as HTMLInputElement).value).toBe("");
  });
  it("客服登录只展示客服页面，Session 失效会卸载业务页面",async()=>{
    api.me.mockResolvedValue({...alice,userId:"S1001",role:"SUPPORT"});
    await render();expect(wrapper.find('[data-test="support"]').exists()).toBe(true);
    expect(wrapper.find('[data-test="customer"]').exists()).toBe(false);
    window.dispatchEvent(new Event("auth-expired"));await flushPromises();
    expect(wrapper.find('[data-test="support"]').exists()).toBe(false);
    expect(wrapper.text()).toContain("登录已失效");
  });
  it("登录失败保留用户名并清空密码，不渲染业务页面",async()=>{
    await render();await wrapper.find('input[autocomplete="username"]').setValue("alice");
    await wrapper.find('input[autocomplete="current-password"]').setValue("wrong");
    api.login.mockRejectedValue(new ApiError(401,"用户名或密码错误"));
    await wrapper.find("form").trigger("submit");await flushPromises();
    expect(wrapper.text()).toContain("用户名或密码错误");
    expect((wrapper.find('input[autocomplete="current-password"]').element as HTMLInputElement).value).toBe("");
    expect(wrapper.find('[data-test="customer"]').exists()).toBe(false);
  });
});
