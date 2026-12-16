package com.activityreservation.api;

import com.activityreservation.admin.AdminDtos;
import com.activityreservation.admin.AdminService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.campus.CampusSchedule;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.security.ActorSupport;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;

    private final CampusSchedule campus;
    public AdminController(AdminService adminService, CampusSchedule campus) {
        this.campus = campus;
        this.adminService = adminService;
    }

    @GetMapping("/campus")
    public CampusSchedule.Snapshot campus(Authentication auth) {
        requireAdmin(auth);
        return campus.overview();
    }

    @PostMapping("/campus/{code}/state/{state}")
    public void sync(Authentication auth, @PathVariable String code, @PathVariable String state) {
        campus.sync(requireAdmin(auth).id(), code, state);
    }

    @PostMapping("/campus/review/{id}")
    public void review(Authentication auth, @PathVariable UUID id, @Valid @RequestBody CampusSchedule.Review review) {
        campus.review(requireAdmin(auth).id(),id,review);
    }

    @PostMapping("/campus/courses")
    public void course(Authentication auth, @Valid @RequestBody CampusSchedule.Slot slot) {
        campus.add(requireAdmin(auth).id(), slot);
    }

    @PostMapping("/campus/courses/{id}/remove")
    public void removeCourse(Authentication auth, @PathVariable UUID id) {
        campus.remove(requireAdmin(auth).id(), id);
    }

    @GetMapping("/overview")
    public AdminDtos.OverviewView overview(Authentication authentication) {
        requireAdmin(authentication);
        return adminService.overview();
    }

    @GetMapping("/resources")
    public List<AdminDtos.AdminResourceView> resources(Authentication authentication) {
        requireAdmin(authentication);
        return adminService.resources();
    }

    @PostMapping("/resources")
    public AdminDtos.AdminResourceView createResource(
            Authentication authentication,
            @Valid @RequestBody AdminDtos.ResourceRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.saveResource(
                actor.id(),
                request.type(),
                request.code(),
                request
        );
    }

    @PutMapping("/resources/{type}/{code}")
    public AdminDtos.AdminResourceView updateResource(
            Authentication authentication,
            @PathVariable ResourceType type,
            @PathVariable String code,
            @Valid @RequestBody AdminDtos.ResourceRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.saveResource(actor.id(), type, code, request);
    }

    @GetMapping("/rules")
    public AdminDtos.RuleView rules(
            Authentication authentication,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String resourceKey
    ) {
        requireAdmin(authentication);
        return adminService.rules(resourceKey);
    }

    @PutMapping("/rules")
    public AdminDtos.RuleView updateRules(
            Authentication authentication,
            @Valid @RequestBody AdminDtos.RuleUpdateRequest request,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String resourceKey
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.updateRules(actor.id(), resourceKey, request);
    }

    @GetMapping("/users")
    public List<AdminDtos.UserAdminView> users(Authentication authentication) {
        requireAdmin(authentication);
        return adminService.users();
    }

    @PutMapping("/users/{id}/permissions")
    public AdminDtos.UserAdminView updatePermissions(
            Authentication authentication,
            @PathVariable String id,
            @Valid @RequestBody AdminDtos.UpdatePermissionsRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.updatePermissions(actor.id(), id, request);
    }

    @GetMapping("/assets")
    public List<AdminDtos.AssetAdminView> assets(
            Authentication authentication,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String equipmentKey,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String state
    ) {
        requireAdmin(authentication);
        return adminService.assets(equipmentKey, state);
    }

    @PutMapping("/assets/{id}")
    public AdminDtos.AssetAdminView updateAsset(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody AdminDtos.UpdateAssetRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.updateAsset(actor.id(), id, request);
    }

    @GetMapping("/maintenance")
    public List<AdminDtos.MaintenanceView> maintenance(
            Authentication authentication,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String assetId,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String status
    ) {
        requireAdmin(authentication);
        return adminService.maintenance(assetId, status);
    }

    @PostMapping("/maintenance")
    public AdminDtos.MaintenanceView createMaintenance(
            Authentication authentication,
            @Valid @RequestBody AdminDtos.CreateMaintenanceRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.createMaintenance(actor.id(), request);
    }

    @PutMapping("/maintenance/{id}/status")
    public AdminDtos.MaintenanceView updateMaintenanceStatus(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody AdminDtos.UpdateMaintenanceStatusRequest request
    ) {
        CampusUser actor = requireAdmin(authentication);
        return adminService.updateMaintenanceStatus(
                actor.id(),
                id,
                request.status()
        );
    }

    private CampusUser requireAdmin(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        if (!actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "ADMIN_REQUIRED",
                    "只有系统管理员可以访问系统管理接口",
                    HttpStatus.FORBIDDEN
            );
        }
        return actor;
    }
}
