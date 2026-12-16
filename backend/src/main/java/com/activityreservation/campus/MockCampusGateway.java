package com.activityreservation.campus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.activityreservation.common.BusinessException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class MockCampusGateway implements CampusGateway {

    private final CampusData data;
    private final List<CampusVenue> baseVenues;
    private final List<CampusEquipment> baseEquipment;
    private final Map<String, CampusVenue> venueOverrides = new ConcurrentHashMap<>();
    private final Map<String, CampusEquipment> equipmentOverrides = new ConcurrentHashMap<>();

    public MockCampusGateway(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("mock/campus-data.json").getInputStream()) {
            this.data = objectMapper.readValue(input, CampusData.class);
            this.baseVenues = List.copyOf(data.venues());
            this.baseEquipment = List.copyOf(data.equipment());
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load mock campus data", exception);
        }
    }

    @Override
    public List<CampusUser> users() {
        return List.copyOf(data.users());
    }

    @Override
    public CampusUser user(String userId) {
        return data.users().stream()
                .filter(item -> item.id().equals(userId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "UNKNOWN_MOCK_USER",
                        "用户不存在：" + userId,
                        HttpStatus.UNAUTHORIZED
                ));
    }

    @Override
    public List<CampusVenue> venues() {
        Map<String, CampusVenue> result = new LinkedHashMap<>();
        baseVenues.forEach(item -> result.put(item.code(), item));
        venueOverrides.forEach(result::put);
        return List.copyOf(result.values());
    }

    @Override
    public CampusVenue venue(String venueCode) {
        return requireVenue(venueCode);
    }

    @Override
    public List<CampusEquipment> equipment() {
        Map<String, CampusEquipment> result = new LinkedHashMap<>();
        baseEquipment.forEach(item -> result.put(item.code(), item));
        equipmentOverrides.forEach(result::put);
        return List.copyOf(result.values());
    }

    @Override
    public CampusEquipment equipment(String equipmentCode) {
        return requireEquipment(equipmentCode);
    }

    @Override
    public boolean canOpenDoor(String userId, String venueCode) {
        Map<String, List<String>> access = data.doorAccess();
        List<String> permissions = access.getOrDefault(userId, List.of());
        return permissions.contains("*") || permissions.contains(venueCode);
    }

    public void upsertVenue(CampusVenue venue) {
        venueOverrides.put(venue.code(), venue);
    }

    public void upsertEquipment(CampusEquipment equipment) {
        equipmentOverrides.put(equipment.code(), equipment);
    }

    public void removeVenueOverride(String venueCode) {
        venueOverrides.remove(venueCode);
    }

    public void removeEquipmentOverride(String equipmentCode) {
        equipmentOverrides.remove(equipmentCode);
    }
}
