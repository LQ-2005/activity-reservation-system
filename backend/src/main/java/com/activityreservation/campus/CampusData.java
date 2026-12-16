package com.activityreservation.campus;

import java.util.List;
import java.util.Map;

public record CampusData(
        List<CampusUser> users,
        List<CampusVenue> venues,
        List<CampusEquipment> equipment,
        Map<String, List<String>> doorAccess
) {
}
