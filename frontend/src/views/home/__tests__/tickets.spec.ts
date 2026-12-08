import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import Antd from "ant-design-vue";
import TicketPanel from "../TicketPanel.vue";
import type { Draft, Ticket } from "@/api/service/ticket";

const api = vi.hoisted(() => ({ getTicketWorkspace: vi.fn(), confirmDraft: vi.fn(), cancelDraft: vi.fn() }));
vi.mock("@/api/service/ticket", () => api);
const draft = (): Draft => ({
  draftId: "D-original", orderId: "O1001", productName: "无线蓝牙耳机", serviceType: "RETURN",
  problemDescription: "商品未使用、包装配件完整，不想要了", policyNote: "待审核，不直接退款", status: "DRAFT",
  createdAt: new Date().toISOString(), expiresAt: new Date(Date.now() + 1800000).toISOString(), ticketId: null,
});
const ticket = (source: Draft): Ticket => ({ ...source, ticketId: "T-once", status: "PENDING_REVIEW" });
let wrapper: ReturnType<typeof mount>;

beforeEach(() => {
  vi.resetAllMocks();
  api.getTicketWorkspace.mockResolvedValue({ draft: draft(), tickets: [] });
});
afterEach(() => wrapper?.unmount());

async function render(busy = false) {
  wrapper = mount(TicketPanel, { props: { chatId: "ui-chat", busy }, global: { plugins: [Antd] } });
  await flushPromises();
}
function button(text: string) {
  return wrapper.findAll("button").find(item => item.text().replace(/\s/g, "") === text)!;
}

describe("草稿核对与确认创建", () => {
  it("展示完整草稿，加载和查看不会自动提交", async () => {
    await render();
    expect(wrapper.text()).toContain("无线蓝牙耳机");
    expect(wrapper.text()).toContain("商品未使用、包装配件完整，不想要了");
    expect(wrapper.text()).toContain("无理由退货");
    expect(wrapper.text()).toContain("尚未创建正式工单");
    expect(api.confirmDraft).not.toHaveBeenCalled();
  });

  it("点击确认只提交一次，成功后展示待审核工单", async () => {
    const source = draft();
    const created = ticket(source);
    let resolve!: (result: Ticket) => void;
    api.confirmDraft.mockReturnValue(new Promise<Ticket>(done => { resolve = done; }));
    await render();
    const confirm = button("确认创建工单");
    await confirm.trigger("click");
    await confirm.trigger("click");
    expect(api.confirmDraft).toHaveBeenCalledTimes(1);
    expect(api.confirmDraft).toHaveBeenCalledWith("ui-chat", "D-original");
    api.getTicketWorkspace.mockResolvedValue({ draft: { ...source, status: "SUBMITTED", ticketId: created.ticketId }, tickets: [created] });
    resolve(created);
    await flushPromises();
    expect(wrapper.text()).toContain("待审核");
    expect(wrapper.findAll('[data-testid="ticket"]')).toHaveLength(1);
    expect(button("确认创建工单")).toBeUndefined();
  });

  it("网络失败保留草稿，同一草稿可重试并恢复结果", async () => {
    api.confirmDraft.mockRejectedValueOnce(new Error("网络中断"));
    await render();
    await button("确认创建工单").trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("提交未确认");
    expect(button("确认创建工单")).toBeDefined();
    const created = ticket(draft());
    api.confirmDraft.mockResolvedValue(created);
    api.getTicketWorkspace.mockResolvedValue({ draft: { ...draft(), status: "SUBMITTED", ticketId: created.ticketId }, tickets: [created] });
    await button("确认创建工单").trigger("click");
    await flushPromises();
    expect(api.confirmDraft.mock.calls.map(call => call[1])).toEqual(["D-original", "D-original"]);
    expect(wrapper.findAll('[data-testid="ticket"]')).toHaveLength(1);
  });

  it("取消草稿不会提交工单，取消后移除确认入口", async () => {
    await render();
    const cancelled = { ...draft(), status: "CANCELLED" };
    api.cancelDraft.mockResolvedValue(cancelled);
    api.getTicketWorkspace.mockResolvedValue({ draft: cancelled, tickets: [] });
    await button("取消草稿").trigger("click");
    await flushPromises();
    expect(api.cancelDraft).toHaveBeenCalledWith("ui-chat", "D-original");
    expect(api.confirmDraft).not.toHaveBeenCalled();
    expect(wrapper.text()).toContain("已取消");
    expect(button("确认创建工单")).toBeUndefined();
  });

  it("聊天生成期间、状态获取失败或草稿到期时禁止提交", async () => {
    await render(true);
    expect(button("确认创建工单").attributes("disabled")).toBeDefined();
    await wrapper.setProps({ busy: false });
    api.getTicketWorkspace.mockRejectedValueOnce(new Error("暂时不可用"));
    await button("刷新状态").trigger("click");
    await flushPromises();
    expect(button("确认创建工单").attributes("disabled")).toBeDefined();
    api.getTicketWorkspace.mockResolvedValue({ draft: { ...draft(), expiresAt: new Date(0).toISOString() }, tickets: [] });
    await button("刷新状态").trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("草稿已到期");
    expect(button("确认创建工单").attributes("disabled")).toBeDefined();
    expect(api.confirmDraft).not.toHaveBeenCalled();
  });

  it("草稿修改后确认的是页面展示的新草稿", async () => {
    await render();
    const edited = { ...draft(), draftId: "D-edited", problemDescription: "买重复了，需要退货，商品未使用" };
    api.getTicketWorkspace.mockResolvedValue({ draft: edited, tickets: [] });
    await button("刷新状态").trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain(edited.problemDescription);
    expect(wrapper.text()).not.toContain(draft().problemDescription);
    api.confirmDraft.mockResolvedValue(ticket(edited));
    await button("确认创建工单").trigger("click");
    await flushPromises();
    expect(api.confirmDraft).toHaveBeenCalledWith("ui-chat", "D-edited");
  });
});

it("用户端显示真实审核状态和说明，不再固定显示待审核",async()=>{
  const source=draft();
  api.getTicketWorkspace.mockResolvedValue({draft:null,tickets:[{...ticket(source),status:"REJECTED",reviewNote:"申请材料不足，请补充商品状态说明"}]});
  await render();
  const card=wrapper.find('[data-testid="ticket"]');
  expect(card.text()).toContain("已驳回");expect(card.text()).toContain("申请材料不足，请补充商品状态说明");
  expect(card.find(".ant-tag").text()).toBe("已驳回");expect(button("查看处理记录")).toBeDefined();
});
