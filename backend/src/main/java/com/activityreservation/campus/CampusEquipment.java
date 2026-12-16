package com.activityreservation.campus;

public record CampusEquipment(
        String code,
        String name,
        int inventory,
        int maintenanceCount
) {
    public int availableInventory() {
        return Math.max(0, inventory - maintenanceCount);
    }
}
