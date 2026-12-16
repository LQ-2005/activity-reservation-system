package com.activityreservation.activity;

import com.activityreservation.domain.ActorRole;
import java.util.LinkedHashMap;
import java.util.Map;
import static com.activityreservation.activity.ActivityDtos.*;

public final class ScenarioPolicy {
    private ScenarioPolicy() {}

    public static Map<ActorRole, String> reviews(Scenario s, int participants) {
        var tasks = new LinkedHashMap<ActorRole, String>();
        boolean event = s.activityType() == ActivityType.PERFORMANCE || s.activityType() == ActivityType.COMPETITION;
        if (s.activityType() == ActivityType.RECRUITMENT || event || s.openScope() != OpenScope.INTERNAL
                || s.riskLevel() == RiskLevel.HIGH) {
            tasks.put(ActorRole.ACTIVITY_REVIEWER, "活动指导审核 · 核对组织资格、活动用途和参与范围");
        }
        if (event || s.openScope() == OpenScope.PUBLIC || s.riskLevel() != RiskLevel.LOW || participants >= 100) {
            tasks.put(ActorRole.SAFETY_REVIEWER, "安全保障审核 · 核对人流、用电和现场保障");
        }
        String type = switch (s.activityType()) {
            case RECRUITMENT -> "社团招新";
            case PERFORMANCE -> "演出";
            case COMPETITION -> "比赛";
            case LECTURE -> "技术讲座";
            case OTHER -> "一般活动";
        };
        String scope = switch (s.openScope()) {
            case INTERNAL -> "组织内部";
            case CAMPUS -> "全校开放";
            case PUBLIC -> "校内外开放";
        };
        String risk = switch (s.riskLevel()) {
            case LOW -> "低风险";
            case MEDIUM -> "中风险";
            case HIGH -> "高风险";
        };
        tasks.replaceAll((role, reason) -> reason + "（场景规则 v1，" + participants + " 人，"
                + type + " / " + scope + " / " + risk + "）");
        return tasks;
    }
}
