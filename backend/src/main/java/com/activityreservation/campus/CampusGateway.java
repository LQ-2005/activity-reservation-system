package com.activityreservation.campus;

import com.activityreservation.common.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.List;

public interface CampusGateway {

    List<CampusUser> users();

    CampusUser user(String userId);

    List<CampusVenue> venues();

    CampusVenue venue(String venueCode);

    List<CampusEquipment> equipment();

    CampusEquipment equipment(String equipmentCode);

    boolean canOpenDoor(String userId, String venueCode);

    default CampusUser requireUser(String userId) {
        return user(userId);
    }

    default CampusVenue requireVenue(String venueCode) {
        return venues().stream()
                .filter(item -> item.code().equals(venueCode))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "UNKNOWN_VENUE",
                        "未找到场地：" + venueCode,
                        HttpStatus.NOT_FOUND
                ));
    }

    default CampusEquipment requireEquipment(String equipmentCode) {
        return equipment().stream()
                .filter(item -> item.code().equals(equipmentCode))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "UNKNOWN_EQUIPMENT",
                        "未找到设备类型：" + equipmentCode,
                        HttpStatus.NOT_FOUND
                ));
    }
}
