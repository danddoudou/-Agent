package ai.spring.demo.ai.playground.services;

import ai.spring.demo.ai.playground.data.TicketWorkflowModels.*;
import ai.spring.demo.ai.playground.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** 人工操作入口。没有 @Tool，模型不能审核；状态更新与审计记录同事务提交。 */
@Service
@Transactional(isolation=Isolation.REPEATABLE_READ)
public class TicketWorkflowService {
    private final TicketWorkflowMapper mapper;
    private final AccountMapper accounts;
    private final Clock clock;
    public TicketWorkflowService(TicketWorkflowMapper mapper,AccountMapper accounts,Clock clock) {
        this.mapper=mapper;this.accounts=accounts;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail ownDetail(String customerId,String ticketId) {
        var ticket=mapper.findOwned(ticketId,customerId);
        if(ticket==null) throw error("TICKET_NOT_FOUND","未找到可访问的工单",404);
        return new Detail(ticket,mapper.history(ticketId));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail supportDetail(String actorId,String ticketId) {
        requireSupport(actorId);
        var ticket=mapper.find(ticketId);
        if(ticket==null) throw error("TICKET_NOT_FOUND","未找到可访问的工单",404);
        return new Detail(ticket,mapper.history(ticketId));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Detail transition(String actorId,String ticketId,TransitionRequest request) {
        var actor=requireSupport(actorId);
        if(request==null || request.action()==null || request.expectedVersion()==null || request.expectedVersion()<0
            || request.requestId()==null || !request.requestId().matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw error("INVALID_ACTION","请提供操作、当前版本和有效请求编号",400);
        String note=request.note()==null ? "" : request.note().trim();
        if(note.length()<5 || note.length()>1000) throw error("INVALID_NOTE","请填写 5 至 1000 字的审核或处理说明（用户可见）",400);
        // 同一工单先取行锁，数据库级别串行化多个客服 / 多个 JVM 的操作。
        var ticket=mapper.lock(ticketId);
        if(ticket==null) throw error("TICKET_NOT_FOUND","未找到可访问的工单",404);
        var previous=mapper.findRequest(ticketId,request.requestId());
        if(previous!=null) {
            if(!previous.actorId().equals(actorId) || previous.action()!=request.action()
                || previous.expectedVersion()!=request.expectedVersion() || !previous.note().equals(note))
                throw error("REQUEST_REUSED","请求编号已用于其他操作，请刷新工单后重试",409);
            return new Detail(ticket,mapper.history(ticketId));
        }
        if(ticket.version()!=request.expectedVersion()) throw error("VERSION_CONFLICT","工单已被其他操作更新，请刷新后重新核对",409);
        Status next=switch(request.action()) {
            case APPROVE -> { requireStatus(ticket,Status.PENDING_REVIEW); yield Status.APPROVED; }
            case REJECT -> { requireStatus(ticket,Status.PENDING_REVIEW); yield Status.REJECTED; }
            case START_PROCESSING -> { requireStatus(ticket,Status.APPROVED); yield Status.PROCESSING; }
            case COMPLETE -> { requireStatus(ticket,Status.PROCESSING); yield Status.COMPLETED; }
        };
        if(mapper.advance(ticketId,ticket.version(),next,note)!=1)
            throw error("VERSION_CONFLICT","工单状态已变化，请刷新后重试",409);
        mapper.insertHistory(ticketId,new History(UUID.randomUUID().toString(),request.requestId(),actorId,
            actor.displayName(),request.action(),ticket.status(),next,ticket.version(),note,Instant.ofEpochMilli(clock.millis())));
        return new Detail(mapper.find(ticketId),mapper.history(ticketId));
    }
    private AccountMapper.Account requireSupport(String id) {
        var account=id==null ? null : accounts.findById(id);
        if(account==null || !account.enabled() || !"SUPPORT".equals(account.role()))
            throw error("FORBIDDEN","仅客服可审核或处理工单",403);
        return account;
    }
    private void requireStatus(TicketSnapshot ticket,Status expected) {
        if(ticket.status()!=expected) throw error("INVALID_TRANSITION","当前状态不允许此操作，请刷新查看工单",409);
    }
    private WorkflowException error(String code,String message,int status) {return new WorkflowException(code,message,status);}
    public static class WorkflowException extends RuntimeException {
        public final String code;public final int status;
        WorkflowException(String code,String message,int status){super(message);this.code=code;this.status=status;}
    }
}
