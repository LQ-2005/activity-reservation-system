package com.activityreservation.catalog;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ResourceImageResolver {

    private static final String BASE = "/images/resources/";

    private static final Map<String, String> VENUE_IMAGES = Map.ofEntries(
            Map.entry("A101", "venue-classroom.jpg"),
            Map.entry("A102", "venue-classroom.jpg"),
            Map.entry("A103", "venue-meeting.jpg"),
            Map.entry("A201", "venue-classroom.jpg"),
            Map.entry("A202", "venue-classroom.jpg"),
            Map.entry("A203", "venue-meeting.jpg"),
            Map.entry("A301", "venue-auditorium.jpg"),
            Map.entry("A302", "venue-auditorium.jpg"),
            Map.entry("B101", "venue-classroom.jpg"),
            Map.entry("B102", "venue-classroom.jpg"),
            Map.entry("B201", "venue-meeting.jpg"),
            Map.entry("B202", "venue-meeting.jpg"),
            Map.entry("B305", "venue-auditorium.jpg"),
            Map.entry("B401", "venue-classroom.jpg"),
            Map.entry("C101", "venue-auditorium.jpg"),
            Map.entry("C201", "venue-art.jpg"),
            Map.entry("C202", "venue-art.jpg"),
            Map.entry("C301", "venue-art.jpg"),
            Map.entry("D101", "venue-exhibition.jpg"),
            Map.entry("D201", "venue-exhibition.jpg"),
            Map.entry("E101", "venue-sports.jpg"),
            Map.entry("E102", "venue-sports.jpg"),
            Map.entry("E201", "venue-track.jpg"),
            Map.entry("F101", "venue-activity.jpg"),
            Map.entry("F102", "venue-classroom.jpg"),
            Map.entry("LIB-R01", "venue-library.jpg"),
            Map.entry("LIB-R02", "venue-library.jpg"),
            Map.entry("ART-01", "venue-art.jpg"),
            Map.entry("MEDIA-01", "venue-studio.jpg"),
            Map.entry("AUDITORIUM", "venue-auditorium.jpg")
    );

    private static final Map<String, String> EQUIPMENT_IMAGES = Map.ofEntries(
            Map.entry("projector", "equipment-projector.jpg"),
            Map.entry("projection-screen", "equipment-projector.jpg"),
            Map.entry("wireless-microphone", "equipment-microphone.jpg"),
            Map.entry("wired-microphone", "equipment-microphone.jpg"),
            Map.entry("microphone-stand", "equipment-microphone.jpg"),
            Map.entry("speaker", "equipment-speaker.jpg"),
            Map.entry("laptop", "equipment-laptop.jpg"),
            Map.entry("whiteboard", "equipment-whiteboard.jpg"),
            Map.entry("flipchart", "equipment-whiteboard.jpg"),
            Map.entry("sign-holder", "equipment-whiteboard.jpg"),
            Map.entry("backdrop-stand", "equipment-whiteboard.jpg"),
            Map.entry("table", "equipment-furniture.jpg"),
            Map.entry("folding-chair", "equipment-furniture.jpg"),
            Map.entry("portable-stage", "equipment-furniture.jpg"),
            Map.entry("lectern", "equipment-furniture.jpg"),
            Map.entry("extension-cord", "equipment-cables.jpg"),
            Map.entry("power-strip", "equipment-cables.jpg"),
            Map.entry("cable-ramp", "equipment-cables.jpg"),
            Map.entry("hdmi-cable", "equipment-cables.jpg"),
            Map.entry("displayport-cable", "equipment-cables.jpg"),
            Map.entry("network-switch", "equipment-cables.jpg"),
            Map.entry("stage-light", "equipment-lighting.jpg"),
            Map.entry("spotlight", "equipment-lighting.jpg"),
            Map.entry("camera", "equipment-camera.jpg"),
            Map.entry("tripod", "equipment-camera.jpg"),
            Map.entry("live-encoder", "equipment-video.jpg"),
            Map.entry("video-switcher", "equipment-video.jpg"),
            Map.entry("field-monitor", "equipment-video.jpg"),
            Map.entry("walkie-talkie", "equipment-radio.jpg"),
            Map.entry("laser-pointer", "equipment-default.jpg")
    );

    public String forVenue(String code) {
        return BASE + VENUE_IMAGES.getOrDefault(code, "venue-activity.jpg");
    }

    public String forEquipment(String code) {
        return BASE + EQUIPMENT_IMAGES.getOrDefault(code, "equipment-default.jpg");
    }
}
