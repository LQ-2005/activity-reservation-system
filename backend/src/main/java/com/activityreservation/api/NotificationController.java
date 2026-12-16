package com.activityreservation.api;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.notification.NotificationDtos;
import com.activityreservation.notification.UserNotificationService;
import com.activityreservation.security.ActorSupport;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final UserNotificationService notificationService;

    public NotificationController(UserNotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<NotificationDtos.NotificationView> list(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return notificationService.list(actor.id());
    }

    @GetMapping("/unread-count")
    public NotificationDtos.UnreadCountView unreadCount(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return new NotificationDtos.UnreadCountView(
                notificationService.unreadCount(actor.id())
        );
    }

    @PostMapping("/{id}/read")
    public NotificationDtos.UnreadCountView markRead(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        notificationService.markRead(actor.id(), id);
        return new NotificationDtos.UnreadCountView(
                notificationService.unreadCount(actor.id())
        );
    }

    @PostMapping("/read-all")
    public NotificationDtos.UnreadCountView markAllRead(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        notificationService.markAllRead(actor.id());
        return new NotificationDtos.UnreadCountView(0);
    }
}
