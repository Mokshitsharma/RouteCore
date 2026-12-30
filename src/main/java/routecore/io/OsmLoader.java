package routecore.io;

import routecore.datastructures.CustomHashMap;
import routecore.datastructures.KDTree;
import routecore.graph.Edge;
import routecore.graph.Graph;
import routecore.graph.Heuristic;
import routecore.graph.Node;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds a road graph from OpenStreetMap data in Overpass JSON form.
 *
 * <ul>
 *   <li>{@code x = longitude}, {@code y = latitude}; edge weights are metres, so
 *       {@link Heuristic#HAVERSINE} is admissible on the result.</li>
 *   <li>One-way roads and roundabouts get edges in the permitted direction only.</li>
 *   <li>Map extracts cut roads at their border, which leaves places that cannot be
 *       reached or left. Only the largest <b>strongly connected</b> part is kept, so
 *       every remaining pair of nodes has a route both ways.</li>
 * </ul>
 */
public final class OsmLoader {

    private OsmLoader() {
    }

    @SuppressWarnings("unchecked")
    public static Graph fromOverpass(Map<String, Object> root) {
        Graph all = new Graph();
        List<Object> elements = (List<Object>) root.get("elements");
        for (Object o : elements) {
            Map<String, Object> e = (Map<String, Object>) o;
            if ("node".equals(e.get("type"))) {
                all.addNode(id(e.get("id")), Json.num(e, "lon"), Json.num(e, "lat"));
            }
        }
        for (Object o : elements) {
            Map<String, Object> e = (Map<String, Object>) o;
            if (!"way".equals(e.get("type"))) continue;
            Map<String, Object> tags = (Map<String, Object>) e.getOrDefault("tags", Map.of());
            if (!tags.containsKey("highway")) continue;
            String oneway = String.valueOf(tags.getOrDefault("oneway", "no"));
            boolean backwards = oneway.equals("-1");
            boolean single = backwards || oneway.equals("yes") || oneway.equals("true") || oneway.equals("1")
                    || (!oneway.equals("no") || !tags.containsKey("oneway")) && "roundabout".equals(tags.get("junction"));

            List<Object> refs = (List<Object>) e.get("nodes");
            for (int i = 0; i + 1 < refs.size(); i++) {
                String a = id(refs.get(backwards ? i + 1 : i));
                String b = id(refs.get(backwards ? i : i + 1));
                if (a.equals(b) || !all.hasNode(a) || !all.hasNode(b)) continue;
                all.addEdge(a, b, Heuristic.HAVERSINE.estimate(all.getNode(a), all.getNode(b)), !single);
            }
        }
        return largestConnectedPart(all);
    }

    private static String id(Object number) {
        return Long.toString(((Double) number).longValue());
    }

    /** The largest set of nodes that can all reach each other: forward reach ∩ backward reach of a node. */
    static Graph largestConnectedPart(Graph graph) {
        Graph reversed = new Graph();
        for (String id : graph.nodeIds()) reversed.addNode(graph.getNode(id));
        for (String id : graph.nodeIds()) {
            for (Edge e : graph.getNeighbors(id)) reversed.addEdge(e.to, e.from, e.weight);
        }

        CustomHashMap<String, Boolean> done = new CustomHashMap<>();
        CustomHashMap<String, Boolean> best = new CustomHashMap<>();
        for (String start : graph.nodeIds()) {
            if (done.containsKey(start)) continue;
            CustomHashMap<String, Boolean> forward = reach(graph, start, done);
            CustomHashMap<String, Boolean> backward = reach(reversed, start, done);
            CustomHashMap<String, Boolean> part = new CustomHashMap<>();
            for (String id : forward.keys()) {
                if (backward.containsKey(id)) part.put(id, true);
            }
            for (String id : part.keys()) done.put(id, true);
            if (part.size() > best.size()) best = part;
        }

        Graph out = new Graph();
        for (String id : graph.nodeIds()) {
            if (best.containsKey(id)) out.addNode(graph.getNode(id));
        }
        for (String id : out.nodeIds()) {
            for (Edge e : graph.getNeighbors(id)) {
                if (out.hasNode(e.to)) out.addEdge(id, e.to, e.weight);
            }
        }
        return out;
    }

    private static CustomHashMap<String, Boolean> reach(Graph g, String start, CustomHashMap<String, Boolean> skip) {
        CustomHashMap<String, Boolean> seen = new CustomHashMap<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        seen.put(start, true);
        queue.add(start);
        while (!queue.isEmpty()) {
            for (Edge e : g.getNeighbors(queue.remove())) {
                if (!seen.containsKey(e.to) && !skip.containsKey(e.to)) {
                    seen.put(e.to, true);
                    queue.add(e.to);
                }
            }
        }
        return seen;
    }

    /** The graph node closest to a place, by straight line. */
    public static String nearestNode(KDTree tree, double lat, double lon, double centreLat) {
        return tree.nearestNeighbor(lon * Math.cos(Math.toRadians(centreLat)), lat).id;
    }

    /** Index for {@link #nearestNode}. Longitudes are scaled, because a degree of longitude is shorter than one of latitude. */
    public static KDTree index(Graph graph, double centreLat) {
        List<KDTree.Point> points = new ArrayList<>();
        for (String id : graph.nodeIds()) {
            Node n = graph.getNode(id);
            points.add(new KDTree.Point(id, n.x * Math.cos(Math.toRadians(centreLat)), n.y));
        }
        return KDTree.build(points);
    }
}
