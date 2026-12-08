import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import Antd from "ant-design-vue";
import Home from "../index.vue";

vi.mock("@/api/service/http", async original => ({...await original<object>(),listSessions:vi.fn(async()=>[{chatId:"owned-chat",createdAt:"now"}])}));
const orders = [{
  orderId: "O1005", customerId: "U1001", productName: "便携显示器",
  customized: false, purchaseDate: "2026-11-23", receivedDate: null, status: "SHIPPED",
}];
const response = () => ({ ok: true, json: async () => orders });
const fetchMock = vi.fn();
const computedStyle = window.getComputedStyle.bind(window);
let wrapper: ReturnType<typeof mount>;

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  vi.stubGlobal("getComputedStyle", (element: Element) => computedStyle(element));
  vi.stubGlobal("matchMedia", vi.fn(() => ({ matches: false, addListener() {}, removeListener() {},
    addEventListener() {}, removeEventListener() {}, dispatchEvent() {} })));
  vi.stubGlobal("ResizeObserver", class { observe() {} unobserve() {} disconnect() {} });
});
afterEach(() => { wrapper?.unmount(); vi.unstubAllGlobals(); });

function render() {
  return mount(Home, { props: {user:{userId:"U1001",username:"alice",displayName:"A",role:"CUSTOMER"}}, global: { plugins: [Antd], stubs: { MessageList: true, TicketPanel: true } } });
}

describe("售后订单列表", () => {
  it("从订单接口加载数据，并正确展示未签收状态", async () => {
    fetchMock.mockResolvedValue(response());
    wrapper = render();
    await flushPromises();
    expect(fetchMock).toHaveBeenCalledWith("/api/orders", expect.objectContaining({credentials:"same-origin"}));
    expect(wrapper.text()).toContain("O1005");
    expect(wrapper.text()).toContain("便携显示器");
    expect(wrapper.text()).toContain("尚未签收");
    expect(wrapper.text()).toContain("已发货");
    expect(wrapper.text()).not.toContain("机票");
  });

  it("接口失败时显示错误，重试成功后恢复订单表格", async () => {
    fetchMock.mockResolvedValueOnce(new Response(null,{status:503})).mockResolvedValueOnce(response());
    wrapper = render();
    await flushPromises();
    expect(wrapper.text()).toContain("请求失败（503）");
    const retry = wrapper.findAll("button").find(button => button.text().replace(/\s/g, "") === "重试");
    expect(retry).toBeDefined();
    await retry!.trigger("click");
    await flushPromises();
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(wrapper.text()).toContain("O1005");
    expect(wrapper.text()).not.toContain("请求失败（503）");
  });
});
