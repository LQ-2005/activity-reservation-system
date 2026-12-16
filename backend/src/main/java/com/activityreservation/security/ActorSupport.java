package com.activityreservation.security;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;

public final class ActorSupport {

    private ActorSupport() {
    }

    public static CampusUser actor(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof CampusUser user)) {
            throw new BusinessException("AUTHENTICATION_REQUIRED", "请先登录", HttpStatus.UNAUTHORIZED);
        }
        return user;
    }
}
