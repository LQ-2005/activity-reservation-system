package com.activityreservation.auth;

import com.activityreservation.campus.CampusUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank(message = "用户名不能为空")
            @Size(max = 128, message = "用户名过长")
            String username,
            @NotBlank(message = "密码不能为空")
            @Size(max = 200, message = "密码过长")
            String password
    ) {
    }

    public record RegisterRequest(
            @NotBlank(message = "姓名不能为空")
            @Size(max = 80, message = "姓名过长")
            String displayName,
            @NotBlank(message = "用户名不能为空")
            @Pattern(
                    regexp = "^[A-Za-z0-9_.-]{4,32}$",
                    message = "用户名需为 4-32 位字母、数字或 ._-"
            )
            String username,
            @NotBlank(message = "密码不能为空")
            @Size(min = 8, max = 72, message = "密码长度需为 8-72 位")
            String password,
            @Size(max = 120, message = "院系或部门过长")
            String department
    ) {
    }

    public record LoginResponse(
            String accessToken,
            String tokenType,
            Instant expiresAt,
            CampusUser user
    ) {
    }
}
