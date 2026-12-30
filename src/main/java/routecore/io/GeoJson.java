package routecore.io;

import routecore.graph.Dijkstra;
import routecore.graph.Graph;
import routecore.graph.Node;
import routecore.routing.Delivery;
import routecore.routing.FleetPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Writes a fleet plan as GeoJSON, which GitHub and geojson.io show as a map. */
public final class GeoJson {

    private static final String[] COLOURS = {"#1f77b4", "#d62728", "#2ca02c", "#9467bd", "#ff7f0e", "#17becf", "#8c564b", "#e377c2"};

    private GeoJson() {
    }

    public static String of(Graph g, String depot, FleetPlanner.Plan plan) {
        List<String> features = new ArrayList<>();
        for (int i = 0; i < plan.trips().size(); i++) {
            String colour = COLOURS[i % COLOURS.length];
            List<String> line = new ArrayList<>();
            String last = depot;
            List<String> visits = new ArrayList<>(plan.trips().get(i).stops().stream().map(Delivery::locationId).toList());
            visits.add(depot);
            for (String next : visits) {
                for (String id : Dijkstra.shortestPath(g, last, next).nodes()) line.add(point(g.getNode(id)));
                last = next;
            }
            features.add(feature("LineString", "[" + String.join(",", line) + "]",
                    "\"name\":\"Vehicle " + (i + 1) + "\",\"stroke\":\"" + colour + "\",\"stroke-width\":4"));
            int stop = 1;
            for (Delivery d : plan.trips().get(i).stops()) {
                features.add(feature("Point", point(g.getNode(d.locationId())), "\"name\":\"" + d.id().replace("\\", "").replace("\"", "")
                        + ", stop " + stop++ + " of vehicle " + (i + 1) + "\",\"marker-size\":\"small\",\"marker-color\":\"" + colour + "\""));
            }
        }
        features.add(feature("Point", point(g.getNode(depot)), "\"name\":\"Depot\",\"marker-color\":\"#000000\""));
        return "{\"type\":\"FeatureCollection\",\"features\":[\n" + String.join(",\n", features) + "\n]}\n";
    }

    private static String feature(String type, String coordinates, String properties) {
        return "{\"type\":\"Feature\",\"properties\":{" + properties + "},\"geometry\":{\"type\":\"" + type + "\",\"coordinates\":" + coordinates + "}}";
    }

    private static String point(Node n) {
        return String.format(Locale.ROOT, "[%.6f,%.6f]", n.x, n.y);
    }
}
