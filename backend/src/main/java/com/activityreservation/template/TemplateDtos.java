package com.activityreservation.template;

import com.activityreservation.domain.ResourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TemplateDtos {

    private TemplateDtos() {
    }

    public record ResourceRequest(
            @NotNull(message = "资源类型不能为空")
            ResourceType resourceType,
            @NotBlank(message = "资源编号不能为空")
            String resourceCode,
            @Positive(message = "资源数量必须大于 0")
            int quantity
    ) {
    }

    public record CreateTemplateRequest(
            @NotBlank(message = "模板名称不能为空")
            @Size(max = 255, message = "模板名称不能超过 255 个字符")
            String name,
            @Size(max = 1000, message = "模板说明不能超过 1000 个字符")
            String description,
            @Min(value = 1, message = "默认参与人数必须大于 0")
            int participantCount,
            @Min(value = 0, message = "布场缓冲不能小于 0")
            int setupBufferMinutes,
            @Min(value = 0, message = "撤场缓冲不能小于 0")
            int cleanupBufferMinutes,
            @Valid
            @NotEmpty(message = "模板至少需要一个资源")
            List<ResourceRequest> resources
    ) {
    }

    public record TemplateResourceView(
            ResourceType resourceType,
            String resourceCode,
            String resourceKey,
            String resourceName,
            int quantity
    ) {
    }

    public record TemplateView(
            UUID id,
            String name,
            String description,
            int participantCount,
            int setupBufferMinutes,
            int cleanupBufferMinutes,
            boolean active,
            int usageCount,
            Instant createdAt,
            List<TemplateResourceView> resources
    ) {
    }
}
