import { request } from "./http";
import type { TicketStatus } from "./workflow";
export type ServiceType = "RETURN" | "EXCHANGE" | "REPAIR";
export interface Draft {
  draftId: string;
  orderId: string;
  productName: string;
  serviceType: ServiceType;
  problemDescription: string;
  policyNote: string;
  status: "DRAFT" | "SUBMITTED" | "CANCELLED" | "REPLACED" | "EXPIRED";
  createdAt: string;
  expiresAt: string;
  ticketId: string | null;
}
export interface Ticket {
  ticketId: string;
  draftId: string;
  orderId: string;
  productName: string;
  serviceType: ServiceType;
  problemDescription: string;
  policyNote: string;
  status: TicketStatus;
  reviewNote?: string | null;
  createdAt: string;
}
export interface TicketWorkspace { draft: Draft | null; tickets: Ticket[] }

export const getTicketWorkspace = (chatId: string) =>
  request<TicketWorkspace>(`/api/tickets/workspace?chatId=${encodeURIComponent(chatId)}`);
export const confirmDraft = (chatId: string, draftId: string) =>
  request<Ticket>(`/api/tickets/drafts/${encodeURIComponent(draftId)}/confirm`, { chatId, confirmed: true });
export const cancelDraft = (chatId: string, draftId: string) =>
  request<Draft>(`/api/tickets/drafts/${encodeURIComponent(draftId)}/cancel`, { chatId });
