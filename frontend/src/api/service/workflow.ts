import { request } from "./http";
export type TicketStatus="PENDING_REVIEW"|"APPROVED"|"REJECTED"|"PROCESSING"|"COMPLETED";
export type Action="APPROVE"|"REJECT"|"START_PROCESSING"|"COMPLETE";
export const statusLabel:Record<TicketStatus,string>={PENDING_REVIEW:"待审核",APPROVED:"审核通过",REJECTED:"已驳回",PROCESSING:"处理中",COMPLETED:"已完成"};
export const actionLabel:Record<Action,string>={APPROVE:"审核通过",REJECT:"驳回申请",START_PROCESSING:"开始处理",COMPLETE:"标记完成"};
export const allowedActions:Record<TicketStatus,Action[]>={PENDING_REVIEW:["APPROVE","REJECT"],APPROVED:["START_PROCESSING"],PROCESSING:["COMPLETE"],REJECTED:[],COMPLETED:[]};
export interface TicketSnapshot {ticketId:string;customerId:string;orderId:string;productName:string;serviceType:string;problemDescription:string;policyNote:string;status:TicketStatus;version:number;reviewNote:string|null;createdAt:string}
export interface History {actionId:string;actorName:string;action:Action;fromStatus:TicketStatus;toStatus:TicketStatus;note:string;createdAt:string}
export interface Detail {ticket:TicketSnapshot;history:History[]}
export interface Command {action:Action;expectedVersion:number;requestId:string;note:string}
export const getSupportDetail=(id:string)=>request<Detail>(`/api/support/tickets/${encodeURIComponent(id)}`);
export const getOwnDetail=(id:string)=>request<Detail>(`/api/tickets/${encodeURIComponent(id)}`);
export const transition=(id:string,body:Command)=>request<Detail>(`/api/support/tickets/${encodeURIComponent(id)}/actions`,body);
export const formatTime=(value:string)=>new Date(value).toLocaleString("zh-CN",{timeZone:"Asia/Shanghai",hour12:false});
