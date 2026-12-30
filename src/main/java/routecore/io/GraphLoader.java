package routecore.io;

import routecore.datastructures.KDTree;
import routecore.graph.Graph;
import routecore.routing.Delivery;
import routecore.routing.Job;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Loads graphs and job lists from the {@code data/} directory.
 *
 * <p>Graph JSON shape:
 * <pre>{@code
 * {
 *   "nodes": [ { "id": "A", "x": 0, "y": 0 }, ... ],
 *   "edges": [ { "from": "A", "to": "B", "weight": 4, "bidirectional": true }, ... ]
 * }
 * }</pre>
 * {@code bidirectional} defaults to {@code true} (roads run both ways unless stated).
 *
 * <p>A file with {@code "elements"} is read as OpenStreetMap data ({@link OsmLoader}).
 *
 * <p>Also accepts a two-file CSV form via {@link #fromCsv}:
 * {@code nodes.csv} = {@code id,x,y} and {@code edges.csv} = {@code from,to,weight[,directed]}.
 */
public final class GraphLoader {

    private GraphLoader() {
    }

    @SuppressWarnings("unchecked")
    public static Graph fromJson(Path jsonFile) throws IOException {
        Map<String, Object> root = Json.parseObject(Files.readString(jsonFile));
        if (root.containsKey("elements")) return OsmLoader.fromOverpass(root);
        Graph g = new Graph();

        List<Object> nodes = (List<Object>) root.getOrDefault("nodes", List.of());
        for (Object o : nodes) {
            Map<String, Object> n = (Map<String, Object>) o;
            g.addNode(Json.str(n, "id"), Json.num(n, "x"), Json.num(n, "y"));
        }

        List<Object> edges = (List<Object>) root.getOrDefault("edges", List.of());
        for (Object o : edges) {
            Map<String, Object> e = (Map<String, Object>) o;
            g.addEdge(Json.str(e, "from"), Json.str(e, "to"),
                    Json.num(e, "weight"), Json.boolOr(e, "bidirectional", true));
        }
        return g;
    }

    public static Graph fromCsv(Path nodesCsv, Path edgesCsv) throws IOException {
        Graph g = new Graph();
        for (String line : Files.readAllLines(nodesCsv)) {
            String[] p = splitRow(line);
            if (p == null || p[0].equalsIgnoreCase("id")) continue;
            g.addNode(p[0].trim(), Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim()));
        }
        for (String line : Files.readAllLines(edgesCsv)) {
            String[] p = splitRow(line);
            if (p == null || p[0].equalsIgnoreCase("from")) continue;
            boolean directed = p.length >= 4 && p[3].trim().equalsIgnoreCase("true");
            g.addEdge(p[0].trim(), p[1].trim(), Double.parseDouble(p[2].trim()), !directed);
        }
        return g;
    }

    /** Job CSV: {@code id,locationId,priority} (header row optional). */
    public static List<Job> jobsFromCsv(Path csv) throws IOException {
        List<Job> out = new ArrayList<>();
        for (String line : Files.readAllLines(csv)) {
            String[] p = splitRow(line);
            if (p == null || p[0].equalsIgnoreCase("id")) continue;
            out.add(new Job(p[0].trim(), p[1].trim(), Integer.parseInt(p[2].trim())));
        }
        return out;
    }

    /**
     * Delivery CSV: {@code id,location,demand,ready,due,service}. The location is a node id or {@code lat;lon}
     * (placed on the nearest road), times are {@code HH:MM}, service is in minutes.
     */
    public static List<Delivery> deliveriesFromCsv(Path csv, UnaryOperator<String> locate) throws IOException {
        List<Delivery> out = new ArrayList<>();
        for (String line : Files.readAllLines(csv)) {
            String[] p = splitRow(line);
            if (p == null || p[0].equalsIgnoreCase("id")) continue;
            if (p.length < 6) throw new IllegalArgumentException("Six columns are needed: " + line);
            out.add(new Delivery(p[0].trim(), locate.apply(p[1].trim()), Double.parseDouble(p[2].trim()),
                    minutes(p[3]), minutes(p[4]), Double.parseDouble(p[5].trim())));
        }
        return out;
    }

    /** Turns {@code lat;lon} into the nearest graph node, and leaves node ids as they are. */
    public static UnaryOperator<String> locator(Graph g) {
        double centre = g.getNode(g.nodeIds().get(0)).y;
        KDTree tree = OsmLoader.index(g, centre);
        return place -> {
            if (!place.contains(";")) return place;
            String[] p = place.split(";");
            return OsmLoader.nearestNode(tree, Double.parseDouble(p[0]), Double.parseDouble(p[1]), centre);
        };
    }

    /** {@code "09:30"} as minutes after midnight. */
    public static double minutes(String time) {
        String[] p = time.trim().split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    private static String[] splitRow(String line) {
        if (line == null) return null;
        String t = line.trim();
        if (t.isEmpty() || t.startsWith("#")) return null;
        return t.split(",");
    }
}
