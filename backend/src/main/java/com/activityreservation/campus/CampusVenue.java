package com.activityreservation.campus;

public record CampusVenue(
        String code,
        String name,
        String building,
        int capacity,
        String openingTime,
        String closingTime,
        boolean doorEnabled
) {
}
