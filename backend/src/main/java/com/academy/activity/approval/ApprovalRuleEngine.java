package com.academy.activity.approval;

import java.util.ArrayList;
import java.util.List;

import com.academy.activity.activity.ActivityApplication;
import org.springframework.stereotype.Component;

@Component
public class ApprovalRuleEngine {

    public List<ApprovalDraft> createTasks(ActivityApplication application) {
        List<ApprovalDraft> drafts = new ArrayList<>();
        drafts.add(new ApprovalDraft("VENUE", "VENUE_MANAGER"));
        if (application.isRequiresEquipment()) {
            drafts.add(new ApprovalDraft("EQUIPMENT", "EQUIPMENT_MANAGER"));
        }
        if (application.getRiskLevel() != com.academy.activity.activity.RiskLevel.LOW
                || application.getParticipantCount() >= 50
                || application.getOpenScope() != com.academy.activity.activity.OpenScope.INTERNAL) {
            drafts.add(new ApprovalDraft("SECURITY", "SECURITY_MANAGER"));
        }
        return drafts;
    }
}

