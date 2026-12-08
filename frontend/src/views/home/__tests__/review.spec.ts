import { afterEach,beforeEach,describe,expect,it,vi } from "vitest";
import {mount,flushPromises} from "@vue/test-utils";
import Antd from "ant-design-vue";
import ReviewPanel from "@/views/ReviewPanel.vue";
import {ApiError} from "@/api/service/http";
import type {Detail,TicketStatus} from "@/api/service/workflow";
const api=vi.hoisted(()=>({getSupportDetail:vi.fn(),transition:vi.fn()}));
vi.mock("@/api/service/workflow",async original=>({...await original<object>(),...api}));
const sample=(status:TicketStatus="PENDING_REVIEW",version=0):Detail=>({ticket:{ticketId:"T-review",customerId:"U1001",orderId:"O1001",productName:"耳机",serviceType:"RETURN",problemDescription:"买重复了，未使用包装完整",policyNote:"须核实商品状态",status,version,reviewNote:null,createdAt:new Date().toISOString()},history:[]});
let wrapper:ReturnType<typeof mount>;
beforeEach(()=>{vi.clearAllMocks();api.getSupportDetail.mockResolvedValue(sample());});
afterEach(()=>wrapper?.unmount());
async function render(){wrapper=mount(ReviewPanel,{props:{ticketId:"T-review"},global:{plugins:[Antd]}});await flushPromises();}
function button(text:string){return wrapper.findAll("button").find(b=>b.text().replace(/\s/g,"")===text)!;}
async function confirm(){wrapper.findComponent({name:"AModal"}).vm.$emit("ok");await flushPromises();}
describe("客服审核操作",()=>{
  it("只允许合法动作，必填说明，点击操作后还须明确确认",async()=>{
    await render();expect(button("审核通过").attributes("disabled")).toBeDefined();
    expect(button("开始处理")).toBeUndefined();expect(button("标记完成")).toBeUndefined();
    await wrapper.find("textarea").setValue("核实商品未使用且包装完整");
    await button("审核通过").trigger("click");expect(api.transition).not.toHaveBeenCalled();
    api.transition.mockResolvedValue(sample("APPROVED",1));await confirm();
    expect(api.transition).toHaveBeenCalledWith("T-review",expect.objectContaining({action:"APPROVE",expectedVersion:0,note:"核实商品未使用且包装完整"}));
    expect(button("开始处理")).toBeDefined();expect(button("驳回申请")).toBeUndefined();
    expect(wrapper.emitted("changed")).toHaveLength(1);
  });
  it("网络失败保留相同操作编号重试，避免重复审核",async()=>{
    await render();await wrapper.find("textarea").setValue("申请材料不充分，暂不通过");await button("驳回申请").trigger("click");
    api.transition.mockRejectedValueOnce(new Error("网络中断"));await confirm();
    const first=JSON.parse(JSON.stringify(api.transition.mock.calls[0][1]));
    api.transition.mockResolvedValue(sample("REJECTED",1));await confirm();
    expect(api.transition.mock.calls[1][1]).toEqual(first);
    expect(wrapper.text()).toContain("该工单已结束");expect(button("审核通过")).toBeUndefined();
  });
  it("版本冲突刷新工单，不能继续提交旧操作",async()=>{
    await render();await wrapper.find("textarea").setValue("核实商品未使用且包装完整");await button("审核通过").trigger("click");
    api.transition.mockRejectedValue(new ApiError(409,"工单已被其他操作更新"));
    api.getSupportDetail.mockResolvedValue(sample("APPROVED",1));await confirm();
    expect(wrapper.text()).toContain("工单已被其他操作更新");expect(button("审核通过")).toBeUndefined();
    await confirm();expect(api.transition).toHaveBeenCalledTimes(1);
    await button("开始处理").trigger("click");api.transition.mockResolvedValue(sample("PROCESSING",2));await confirm();
    expect(api.transition.mock.calls[1][1].expectedVersion).toBe(1);
  });
  it("已完成工单只展示历史，不显示状态修改操作",async()=>{
    const completed=sample("COMPLETED",3);
    completed.history=[{actionId:"A-1",actorName:"客服",action:"COMPLETE",fromStatus:"PROCESSING",toStatus:"COMPLETED",note:"模拟处理完成，已记录处理结果",createdAt:new Date().toISOString()}];
    api.getSupportDetail.mockResolvedValue(completed);await render();
    expect(wrapper.text()).toContain("模拟处理完成，已记录处理结果");expect(wrapper.find("textarea").exists()).toBe(false);
    expect(api.transition).not.toHaveBeenCalled();
  });
});
