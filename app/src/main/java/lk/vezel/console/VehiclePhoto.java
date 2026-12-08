package lk.vezel.console;

/** The theme and the displayed car lights select independent axes of the supplied photo set. */
final class VehiclePhoto {
    private VehiclePhoto() {}

    static String asset(boolean night, boolean lightsOn) {
        if (night) return lightsOn ? "vehicle/night-on.png" : "vehicle/night-off.png";
        return lightsOn ? "vehicle/day-on.png" : "vehicle/day-off.png";
    }
}
