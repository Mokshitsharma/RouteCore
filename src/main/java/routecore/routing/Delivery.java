package routecore.routing;

import java.util.Objects;

/**
 * One stop for {@link FleetPlanner}.
 *
 * @param demand  load it takes from the vehicle
 * @param ready   earliest start at the door; a vehicle that is early waits
 * @param due     latest start at the door
 * @param service time spent at the door
 */
public record Delivery(String id, String locationId, double demand, double ready, double due, double service) {
    public Delivery {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(locationId, "locationId");
        if (demand < 0 || service < 0 || due < ready) {
            throw new IllegalArgumentException("Impossible delivery: " + id);
        }
    }
}
