package routecore.bench;

import routecore.datastructures.KDTree;
import routecore.graph.AStar;
import routecore.graph.Dijkstra;
import routecore.graph.Graph;
import routecore.graph.Heuristic;
import routecore.graph.SearchResult;
import routecore.io.GraphLoader;
import routecore.routing.Delivery;
import routecore.routing.FleetPlanner;
import routecore.routing.Route;
import routecore.routing.RouteOptimizer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Concrete evidence that the hand-built structures beat the naive baselines.
 * Prints plain tables to stdout — copy/paste straight into interview notes.
 *
 * <ol>
 *   <li><b>KD-tree nearest-neighbour vs brute-force linear scan</b> at N = 100 /
 *       1 000 / 10 000 / 100 000. Both are checked to return the same answer; the
 *       table reports the speedup.</li>
 *   <li><b>A* vs Dijkstra</b> on a grid graph: same optimal path length, but A*
 *       with a Euclidean heuristic settles far fewer nodes.</li>
 * </ol>
 */
public final class BenchmarkRunner {

    private BenchmarkRunner() {
    }

    public static void main(String[] args) throws IOException {
        String which = args.length > 0 ? args[0] : "all";
        if (which.equals("all") || which.equals("kdtree")) benchKdTree();
        if (which.equals("all") || which.equals("astar")) benchAStarVsDijkstra();
        if (which.equals("all") || which.equals("roads")) benchRoads();
        if (which.equals("all") || which.equals("fleet")) benchFleet();
        if (which.equals("all") || which.equals("solomon")) benchSolomon();
        if (which.equals("real")) RealRoutes.main(Arrays.copyOfRange(args, 1, args.length));  // not in "all": the data is separate
    }

    // --- 3. Real roads ------------------------------------------------------

    public static void benchRoads() throws IOException {
        Graph g = GraphLoader.fromJson(Path.of("data/indore_roads.json"));
        System.out.printf("== A* (haversine) vs Dijkstra on the roads of central Indore: %d nodes, %d edges, 500 random trips ==%n",
                g.nodeCount(), g.edgeCount());
        List<String> ids = g.nodeIds();
        Random rnd = new Random(42);
        long dijkstra = 0, astar = 0;
        boolean same = true;
        for (int i = 0; i < 500; i++) {
            String a = ids.get(rnd.nextInt(ids.size())), b = ids.get(rnd.nextInt(ids.size()));
            SearchResult d = Dijkstra.search(g, a, b);
            SearchResult s = AStar.search(g, a, b, Heuristic.HAVERSINE);
            same &= Math.abs(d.path.cost() - s.path.cost()) < 1e-6;
            dijkstra += d.nodesExpanded;
            astar += s.nodesExpanded;
        }
        System.out.printf("nodes expanded per trip: Dijkstra %d, A* %d (%.1fx less work), same cost: %s%n%n",
                dijkstra / 500, astar / 500, (double) dijkstra / astar, same ? "yes" : "NO");
    }

    // --- 4. Fleet planning ----------------------------------------------------

    /** Random deliveries on real roads: the planner against always driving to the nearest next stop. */
    public static void benchFleet() throws IOException {
        Graph g = GraphLoader.fromJson(Path.of("data/indore_roads.json"));
        Route.DistanceFn roads = RouteOptimizer.dijkstraDistance(g);
        List<String> ids = g.nodeIds();
        System.out.println("== Fleet planner vs nearest-first dispatch, central Indore, 60 deliveries with time windows ==");
        System.out.printf("%5s | %12s | %8s | %12s | %8s | %s%n", "day", "nearest (km)", "vehicles", "planner (km)", "vehicles", "shorter");
        double before = 0, after = 0;
        for (int day = 1; day <= 10; day++) {
            Random rnd = new Random(day);
            List<Delivery> work = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                int from = rnd.nextInt(3) == 0 ? 0 : 60 * rnd.nextInt(6);
                work.add(new Delivery("D" + i, ids.get(rnd.nextInt(ids.size())), 1 + rnd.nextInt(8), from, from == 0 ? 480 : from + 120, 5));
            }
            FleetPlanner.Fleet fleet = new FleetPlanner.Fleet(ids.get(rnd.nextInt(ids.size())), 30, 60, 20_000 / 60.0, 0, 540);
            FleetPlanner.Plan simple = FleetPlanner.nearestFirst(fleet, work, roads);
            FleetPlanner.Plan plan = FleetPlanner.plan(fleet, work, roads);
            if (!plan.unserved().isEmpty() || !simple.unserved().isEmpty()) throw new IllegalStateException("Unserved deliveries");
            before += simple.distance();
            after += plan.distance();
            System.out.printf("%5d | %12.1f | %8d | %12.1f | %8d | %6.1f%%%n", day, simple.distance() / 1000, simple.trips().size(),
                    plan.distance() / 1000, plan.trips().size(), 100 * (1 - plan.distance() / simple.distance()));
        }
        System.out.printf("All 10 days: %.1f km -> %.1f km (%.1f%% shorter)%n%n", before / 1000, after / 1000, 100 * (1 - after / before));
    }

    // --- 1. KD-tree vs brute force ----------------------------------------

    public static void benchKdTree() {
        System.out.println("== KD-tree nearest-neighbour vs brute-force linear scan ==");
        System.out.printf("%10s | %12s | %12s | %9s | %s%n",
                "N", "brute (ms)", "kd-tree (ms)", "speedup", "answers match");
        int queries = 2_000;
        long seed = 42;
        for (int n : new int[]{100, 1_000, 10_000, 100_000}) {
            Random rnd = new Random(seed);
            List<KDTree.Point> pts = new ArrayList<>(n);
            for (int k = 0; k < n; k++) {
                pts.add(new KDTree.Point("p" + k, rnd.nextDouble() * 1_000, rnd.nextDouble() * 1_000));
            }
            KDTree tree = KDTree.build(pts);

            double[][] qs = new double[queries][2];
            for (int q = 0; q < queries; q++) {
                qs[q][0] = rnd.nextDouble() * 1_000;
                qs[q][1] = rnd.nextDouble() * 1_000;
            }

            boolean match = true;
            long t0 = System.nanoTime();
            String[] bruteAns = new String[queries];
            for (int q = 0; q < queries; q++) {
                bruteAns[q] = bruteNearest(pts, qs[q][0], qs[q][1]).id;
            }
            long bruteNs = System.nanoTime() - t0;

            t0 = System.nanoTime();
            for (int q = 0; q < queries; q++) {
                String kd = tree.nearestNeighbor(qs[q][0], qs[q][1]).id;
                if (!kd.equals(bruteAns[q])) match = false;
            }
            long kdNs = System.nanoTime() - t0;

            System.out.printf("%10d | %12.2f | %12.2f | %8.1fx | %s%n",
                    n, bruteNs / 1e6, kdNs / 1e6, (double) bruteNs / kdNs, match ? "yes" : "NO");
        }
        System.out.println();
    }

    private static KDTree.Point bruteNearest(List<KDTree.Point> pts, double qx, double qy) {
        KDTree.Point best = null;
        double bestD = Double.POSITIVE_INFINITY;
        for (KDTree.Point p : pts) {
            double d = p.dist2(qx, qy);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    // --- 2. A* vs Dijkstra ----------------------------------------------

    public static void benchAStarVsDijkstra() {
        System.out.println("== A* (Euclidean heuristic) vs Dijkstra on a grid graph ==");
        System.out.printf("%8s | %10s | %14s | %14s | %9s | %s%n",
                "grid", "nodes", "Dijkstra exp.", "A* expanded", "less work", "same cost");
        for (int side : new int[]{20, 50, 100, 200}) {
            Graph g = grid(side);
            String src = "0_0";
            String dst = (side - 1) + "_" + (side - 1);

            SearchResult d = Dijkstra.search(g, src, dst);
            SearchResult a = AStar.search(g, src, dst, Heuristic.EUCLIDEAN);

            boolean sameCost = Math.abs(d.path.cost() - a.path.cost()) < 1e-6;
            System.out.printf("%8s | %10d | %14d | %14d | %8.1fx | %s%n",
                    side + "x" + side, g.nodeCount(), d.nodesExpanded, a.nodesExpanded,
                    (double) d.nodesExpanded / a.nodesExpanded, sameCost ? "yes" : "NO");
        }
        System.out.println();
    }

    /**
     * side x side lattice, node ids "row_col", 8-connected with <b>true Euclidean
     * edge weights</b> (1 for orthogonal, sqrt(2) for diagonal).
     *
     * <p>The weights matter for the A* demo: when the graph metric really is
     * geometric distance, the straight-line heuristic is both admissible and a
     * tight estimate, so A* prunes hard. On a 4-connected unit grid the true metric
     * is Manhattan, the Euclidean heuristic barely prunes, and A* ~= Dijkstra --
     * which would make the benchmark misleading.
     */
    public static Graph grid(int side) {
        Graph g = new Graph();
        for (int r = 0; r < side; r++) {
            for (int c = 0; c < side; c++) {
                g.addNode(r + "_" + c, c, r);
            }
        }
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < side; r++) {
            for (int c = 0; c < side; c++) {
                for (int[] d : dirs) {
                    int nr = r + d[0];
                    int nc = c + d[1];
                    if (nr < 0 || nr >= side || nc < 0 || nc >= side) continue;
                    double w = (d[0] != 0 && d[1] != 0) ? Math.sqrt(2) : 1.0;
                    g.addEdge(r + "_" + c, nr + "_" + nc, w, true);
                }
            }
        }
        return g;
    }

    // --- 5. Published test problems ---------------------------------------------

    /** Solomon's 100-customer problems (1987) against the best plans ever published for them. */
    public static void benchSolomon() throws IOException {
        System.out.println("== Fleet planner on Solomon's problems, 100 customers ==");
        System.out.printf("%6s | %8s | %8s | %10s | %8s | %s%n", "file", "distance", "vehicles", "best known", "vehicles", "gap");
        String[] names = {"C101", "R101", "RC101"};
        double[] best = {828.94, 1650.80, 1696.94};
        int[] vehicles = {10, 19, 14};
        for (int i = 0; i < names.length; i++) {
            FleetPlanner.Plan plan = solomon(Path.of("data/solomon/" + names[i] + ".txt"));
            System.out.printf("%6s | %8.2f | %8d | %10.2f | %8d | %.1f%%%n", names[i], plan.distance(), plan.trips().size(),
                    best[i], vehicles[i], 100 * (plan.distance() / best[i] - 1));
        }
        System.out.println();
    }

    /** Reads and plans one problem in Solomon's text format. Line 5 has the fleet, customers start at line 10. */
    public static FleetPlanner.Plan solomon(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        String[] fleet = lines.get(4).trim().split("\\s+");
        Graph g = new Graph();
        List<Delivery> work = new ArrayList<>();
        double close = 0;
        for (String line : lines.subList(9, lines.size())) {
            if (line.isBlank()) continue;
            String[] c = line.trim().split("\\s+");
            g.addNode(c[0], Double.parseDouble(c[1]), Double.parseDouble(c[2]));
            if (c[0].equals("0")) {
                close = Double.parseDouble(c[5]);
            } else {
                work.add(new Delivery(c[0], c[0], Double.parseDouble(c[3]), Double.parseDouble(c[4]), Double.parseDouble(c[5]), Double.parseDouble(c[6])));
            }
        }
        return FleetPlanner.plan(new FleetPlanner.Fleet("0", Integer.parseInt(fleet[0]), Double.parseDouble(fleet[1]), 1, 0, close),
                work, RouteOptimizer.straightLineDistance(g));
    }
}
