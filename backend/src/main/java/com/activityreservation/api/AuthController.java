package com.activityreservation.api;

import com.activityreservation.auth.AuthDtos;
import com.activityreservation.auth.AuthService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.security.ActorSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(
            @Valid @RequestBody AuthDtos.LoginRequest request,
            HttpServletRequest servletRequest
    ) {
        return authService.login(request, servletRequest.getHeader("User-Agent"));
    }

    @PostMapping("/register")
    public AuthDtos.LoginResponse register(
            @Valid @RequestBody AuthDtos.RegisterRequest request,
            HttpServletRequest servletRequest
    ) {
        return authService.register(request, servletRequest.getHeader("User-Agent"));
    }

    @GetMapping("/me")
    public CampusUser me(Authentication authentication) {
        return ActorSupport.actor(authentication);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(Authentication authentication) {
        ActorSupport.actor(authentication);
        if (authentication.getDetails() instanceof UUID sessionId) {
            authService.logout(sessionId);
        }
    }
}
