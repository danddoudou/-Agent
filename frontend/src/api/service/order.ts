import { request } from "./http";
export interface Order {
  orderId: string;
  customerId: string;
  productName: string;
  customized: boolean;
  purchaseDate: string;
  receivedDate: string | null;
  status: "SHIPPED" | "RECEIVED";
}

export const getOrders = () => request<Order[]>("/api/orders");
