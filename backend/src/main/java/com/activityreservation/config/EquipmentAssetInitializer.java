package com.activityreservation.config;

import com.activityreservation.campus.CampusEquipment;
import com.activityreservation.campus.CampusGateway;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

@Component
@Order(15)
public class EquipmentAssetInitializer implements ApplicationRunner {

    private final CampusGateway campusGateway;
    private final JdbcTemplate jdbcTemplate;

    public EquipmentAssetInitializer(CampusGateway campusGateway, JdbcTemplate jdbcTemplate) {
        this.campusGateway = campusGateway;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        campusGateway.equipment().forEach(this::ensureAssets);
    }

    public void ensureAssets(CampusEquipment equipment) {
        String resourceKey = "EQUIPMENT:" + equipment.code();
        String prefix = equipment.code().replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        for (int index = 1; index <= equipment.inventory(); index++) {
            String assetCode = "%s-%03d".formatted(prefix, index);
            String state = index <= equipment.maintenanceCount() ? "MAINTENANCE" : "AVAILABLE";
            UUID id = UUID.nameUUIDFromBytes(
                    ("equipment-asset:" + equipment.code() + ":" + index)
                            .getBytes(StandardCharsets.UTF_8)
            );
            jdbcTemplate.update(
                    """
                    INSERT INTO equipment_asset (
                        id, equipment_key, asset_code, serial_number, state,
                        current_location, notes
                    ) VALUES (?, ?, ?, ?, ?, '设备仓库', ?)
                    ON CONFLICT (id) DO NOTHING
                    """,
                    id,
                    resourceKey,
                    assetCode,
                    "SN-" + assetCode,
                    state,
                    index <= equipment.maintenanceCount() ? "初始维护中" : null
            );
        }
    }
}
