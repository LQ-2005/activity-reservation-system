package com.activityreservation.api;

import com.activityreservation.audit.AuditDtos;
import com.activityreservation.audit.AuditService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.security.ActorSupport;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping("/status-history")
    public List<AuditDtos.StatusHistoryView> statusHistory(
            Authentication authentication,
            @RequestParam(required = false) UUID applicationId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        requireAdmin(authentication);
        return auditService.statusHistory(applicationId, limit);
    }

    @GetMapping("/approval-history")
    public List<AuditDtos.ApprovalHistoryView> approvalHistory(
            Authentication authentication,
            @RequestParam(required = false) UUID applicationId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        requireAdmin(authentication);
        return auditService.approvalHistory(applicationId, limit);
    }

    @GetMapping("/audit-log")
    public List<AuditDtos.OperationAuditView> operationAudit(
            Authentication authentication,
            @RequestParam(required = false) UUID aggregateId,
            @RequestParam(required = false) String action,
            @RequestParam(defaultValue = "100") int limit
    ) {
        requireAdmin(authentication);
        return auditService.operationAudit(aggregateId, action, limit);
    }

    private void requireAdmin(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        if (!actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "ADMIN_REQUIRED",
                    "只有系统管理员可以查看审计记录",
                    HttpStatus.FORBIDDEN
            );
        }
    }
}
