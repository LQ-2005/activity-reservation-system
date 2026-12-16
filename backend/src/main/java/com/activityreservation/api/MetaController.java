package com.activityreservation.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class MetaController {

    private final String campusMode;

    public MetaController(@Value("${app.campus.mode}") String campusMode) {
        this.campusMode = campusMode;
    }

    @GetMapping("/meta/bootstrap")
    public BootstrapView bootstrap() {
        return new BootstrapView(
                "0.1.0-framework",
                campusMode,
                true,
                true,
                "Bearer",
                "系统服务运行正常。"
        );
    }

    public record BootstrapView(
            String version,
            String campusMode,
            boolean mockCampus,
            boolean deterministicPlanning,
            String authenticationScheme,
            String notice
    ) {
    }
}
