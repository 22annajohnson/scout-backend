package com.scout.backend.domain.profile;

import com.scout.backend.domain.availability.WeeklyAvailability;
import java.util.*;

/** Private editor state. Publication eligibility is deliberately evaluated separately from saving. */
public record ProfileDraft(String firstName, Integer age, String sportId, List<UUID> photoIds,
        String bio, String skill, String intensity, Set<String> intents, Location location,
        WeeklyAvailability availability) {
    public static final Set<String> SKILLS = Set.of("justStarting", "gettingComfortable", "confident");
    public static final Set<String> INTENSITIES = Set.of("goodCompany", "challenge");
    public static final Set<String> INTENTS = Set.of("regularPartner", "pickupGames", "learnTogether", "tournaments");
    public record Location(double latitude, double longitude, int radiusMiles) {
        public Location {
            if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || latitude < -90 || latitude > 90
                    || longitude < -180 || longitude > 180 || radiusMiles < 1 || radiusMiles > 62)
                throw new IllegalArgumentException("Invalid location");
            latitude = Math.round(latitude * 100d) / 100d;
            longitude = Math.round(longitude * 100d) / 100d;
        }
        public double distanceMiles(Location other) {
            double lat = Math.toRadians(other.latitude - latitude);
            double lon = Math.toRadians(other.longitude - longitude);
            double a = Math.pow(Math.sin(lat / 2), 2) + Math.cos(Math.toRadians(latitude))
                * Math.cos(Math.toRadians(other.latitude)) * Math.pow(Math.sin(lon / 2), 2);
            return 3958.7613 * 2 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, a))));
        }
    }
    public ProfileDraft {
        photoIds = List.copyOf(photoIds); intents = Set.copyOf(intents);
        if (firstName != null) firstName = firstName.strip();
        bio = Objects.requireNonNull(bio).strip();
        if (firstName != null && (firstName.isEmpty() || length(firstName) > 80)
                || age != null && (age < 18 || age > 150)
                || sportId != null && !sportId.equals("pickleball")
                || photoIds.size() > 3 || new HashSet<>(photoIds).size() != photoIds.size()
                || length(bio) > 200 || skill != null && !SKILLS.contains(skill)
                || intensity != null && !INTENSITIES.contains(intensity) || !INTENTS.containsAll(intents))
            throw new IllegalArgumentException("Invalid private profile values");
    }
    private static int length(String text) { return text.codePointCount(0, text.length()); }
    public Map<String, String> missingRequirements() {
        var missing = new LinkedHashMap<String,String>();
        if (firstName == null) missing.put("firstName", "Enter your name.");
        if (age == null) missing.put("age", "Enter your age.");
        if (sportId == null) missing.put("sportId", "Choose your sport.");
        if (photoIds.isEmpty()) missing.put("photoIds", "Add at least one photo.");
        if (bio.isBlank()) missing.put("bio", "Add a short introduction.");
        if (skill == null) missing.put("skill", "Choose your experience level.");
        if (intensity == null) missing.put("intensity", "Choose your play preference.");
        if (intents.isEmpty()) missing.put("intents", "Choose what you are looking for.");
        if (location == null) missing.put("location", "Add your location and search radius.");
        if (availability == null || availability.windows().isEmpty()) missing.put("availability", "Add at least one available time.");
        return Collections.unmodifiableMap(missing);
    }
    public boolean complete() { return missingRequirements().isEmpty(); }
    public String nextSection() {
        var missing = missingRequirements();
        if (missing.containsKey("firstName") || missing.containsKey("age") || missing.containsKey("sportId")) return "basics";
        if (missing.containsKey("photoIds") || missing.containsKey("bio")) return "photosBio";
        if (missing.containsKey("skill") || missing.containsKey("intensity") || missing.containsKey("intents")) return "game";
        if (missing.containsKey("location")) return "location";
        if (missing.containsKey("availability")) return "availability";
        return "overview";
    }
    public int completedEssentials() {
        return (!photoIds.isEmpty() && !bio.isBlank() ? 1 : 0)
            + (skill != null && intensity != null && !intents.isEmpty() ? 1 : 0)
            + (availability != null && !availability.windows().isEmpty() ? 1 : 0);
    }
}
