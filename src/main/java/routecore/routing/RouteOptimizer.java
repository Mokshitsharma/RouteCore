package routecore.routing;

import routecore.datastructures.CustomHashMap;
import routecore.graph.Dijkstra;
import routecore.graph.Graph;
import routecore.graph.Node;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Single-vehicle route construction and improvement — the classic TSP/VRP-lite
 * heuristic pair.
 *
 * <h2>1. Nearest-neighbour construction</h2>
 * Start at the depot; repeatedly hop to the closest not-yet-visited stop; return to
 * the depot. Greedy and fast — O(n^2) distance lookups for n stops — but it can be
 * ~25% worse than optimal because early greedy choices strand far-away stops that
 * must be mopped up with long legs at the end.
 *
 * <h2>2. 2-opt improvement (local search)</h2>
 * Repeatedly pick two edges of the tour, delete them, and reconnect the tour the
 * only other way possible — which reverses the segment between them. Keep the swap
 * whenever it shortens the tour; stop when a full pass finds no improving swap
 * (a 2-opt local optimum). Each pass is O(n^2); the number of passes is small in
 * practice. 2-opt removes route "crossings" and typically recovers most of the gap
 * to optimal.
 *
 * <h2>3. Or-opt and restarts</h2>
 * {@link #optimize} also moves short runs of stops elsewhere, which matters when A to B
 * and B to A take different times, and restarts the search from small random changes.
 *
 * <p>Design choices / interview talking points:
 * <ul>
 *   <li><b>Why heuristics at all?</b> Exact TSP is NP-hard; for n beyond ~15 the
 *       exact DP (Held-Karp, O(n^2 2^n)) is infeasible. Construction + local search
 *       gives a good tour in polynomial time.</li>
 *   <li><b>Distance abstraction</b>: the optimizer never touches the graph directly.
 *       Feed it a {@link Route.DistanceFn}. {@link #dijkstraDistance(Graph)} builds
 *       one from true road-network shortest paths (with memoised single-source
 *       trees); {@link #straightLineDistance(Graph)} uses Euclidean coords.</li>
 *   <li><b>First-improvement vs best-improvement</b>: this uses first-improvement
 *       (apply the first shortening swap found) — fewer distance evaluations per
 *       pass, usually similar final quality.</li>
 * </ul>
 */
public final class RouteOptimizer {

    private static final double EPS = 1e-9;
    /** Restarts of the search in {@link #optimize}: more is slower and slightly better. */
    private static final int KICKS = 300;
    /** Longest run of stops moved by one restart. */
    private static final int MAX_KICK = 30;

    private RouteOptimizer() {
    }

    /** Greedy nearest-neighbour tour: depot -> ... -> depot. O(n^2) distance calls. */
    public static Route nearestNeighborRoute(String depot, List<String> stops, Route.DistanceFn dist) {
        List<String> remaining = new ArrayList<>(stops);
        List<String> order = new ArrayList<>();
        order.add(depot);
        String current = depot;
        while (!remaining.isEmpty()) {
            String best = null;
            double bestD = Double.POSITIVE_INFINITY;
            for (String s : remaining) {
                double d = dist.distance(current, s);
                if (d < bestD) {
                    bestD = d;
                    best = s;
                }
            }
            order.add(best);
            remaining.remove(best);
            current = best;
        }
        order.add(depot);
        return new Route(order);
    }

    /**
     * 2-opt local search until no improving swap remains (or {@code maxPasses} is hit).
     * Returns a new {@link Route}; the input is not mutated.
     */
    public static Route twoOptImprove(Route route, Route.DistanceFn dist, int maxPasses) {
        double[][] d = matrix(route, dist);
        int[] tour = identity(d.length);
        int passes = 0;
        while (passes < maxPasses && twoOptPass(tour, d)) passes++;
        return reorder(route, tour);
    }

    public static Route twoOptImprove(Route route, Route.DistanceFn dist) {
        return twoOptImprove(route, dist, 100);
    }

    /**
     * Build a NN route, 2-opt and Or-opt it until neither helps, then try to escape that local
     * optimum: swap two neighbouring segments, search again, and keep the result unless it is
     * longer (<i>iterated local search</i>). The random seed is fixed, so the same input always
     * gives the same route, and the result is never longer than the NN route.
     */
    public static Route optimize(String depot, List<String> stops, Route.DistanceFn dist) {
        Route start = nearestNeighborRoute(depot, stops, dist);
        double[][] d = matrix(start, dist);
        int[] tour = identity(d.length);
        localSearch(tour, d);
        int stopCount = tour.length - 2;
        if (stopCount >= 4) {
            Random rnd = new Random(1);
            double length = length(tour, d);
            for (int kick = 0; kick < KICKS; kick++) {
                int[] next = tour.clone();
                swapSegments(next, rnd);
                localSearch(next, d);
                double now = length(next, d);
                if (now <= length) {
                    tour = next;
                    length = now;
                }
            }
        }
        return reorder(start, tour);
    }

    /** Swaps two adjacent runs of stops. No link changes direction, and 2-opt cannot easily undo it. */
    private static void swapSegments(int[] t, Random rnd) {
        int longest = Math.min(MAX_KICK, (t.length - 2) / 2);
        int a = 1 + rnd.nextInt(longest), b = 1 + rnd.nextInt(longest);
        int from = 1 + rnd.nextInt(t.length - 1 - a - b);
        int[] first = Arrays.copyOfRange(t, from, from + a);
        System.arraycopy(t, from + a, t, from, b);
        System.arraycopy(first, 0, t, from + b, a);
    }

    private static double length(int[] t, double[][] d) {
        double sum = 0;
        for (int i = 0; i + 1 < t.length; i++) sum += d[t[i]][t[i + 1]];
        return sum;
    }

    private static void localSearch(int[] tour, double[][] d) {
        while (twoOptPass(tour, d) | orOptPass(tour, d)) {
            // every pass that returns true made the tour shorter, so this ends
        }
    }

    /**
     * One pass over all segments {@code i..k}. Reversing a segment drives its inner links
     * the other way, and with one-way streets or travel times that costs something else,
     * so both directions are summed while {@code k} grows. Still O(1) per candidate.
     */
    private static boolean twoOptPass(int[] t, double[][] d) {
        boolean improved = false;
        // Endpoints (0 and length-1) are the depot and stay fixed.
        for (int i = 1; i < t.length - 2; i++) {
            double forward = 0, backward = 0;
            for (int k = i + 1; k < t.length - 1; k++) {
                forward += d[t[k - 1]][t[k]];
                backward += d[t[k]][t[k - 1]];
                double before = d[t[i - 1]][t[i]] + forward + d[t[k]][t[k + 1]];
                double after = d[t[i - 1]][t[k]] + backward + d[t[i]][t[k + 1]];
                if (after + EPS < before) {
                    reverse(t, i, k);
                    double swap = forward;
                    forward = backward;
                    backward = swap;
                    improved = true;
                }
            }
        }
        return improved;
    }

    /**
     * Or-opt: move a run of one to three stops to its best other place, either way round.
     * It repairs what 2-opt cannot when reversing a long segment is expensive. O(n^2) per pass.
     */
    private static boolean orOptPass(int[] t, double[][] d) {
        boolean improved = false;
        for (int len = 1; len <= 3; len++) {
            for (int i = 1; i + len < t.length; i++) {
                int j = i + len - 1;  // the run is t[i..j]
                int first = t[i], last = t[j];
                double turn = 0;      // extra cost inside the run when it is driven backwards
                for (int m = i; m < j; m++) turn += d[t[m + 1]][t[m]] - d[t[m]][t[m + 1]];
                double saved = d[t[i - 1]][first] + d[last][t[j + 1]] - d[t[i - 1]][t[j + 1]];
                double best = saved - EPS;
                int at = -1;
                boolean turned = false;
                for (int p = 0; p < t.length - 1; p++) {
                    if (p >= i - 1 && p <= j) continue;  // between t[p] and t[p+1], outside the run
                    int a = t[p], b = t[p + 1];
                    double same = d[a][first] + d[last][b] - d[a][b];
                    double back = d[a][last] + d[first][b] - d[a][b] + turn;
                    if (Math.min(same, back) < best) {
                        best = Math.min(same, back);
                        at = p;
                        turned = back < same;
                    }
                }
                if (at < 0) continue;
                if (turned) reverse(t, i, j);
                int[] run = Arrays.copyOfRange(t, i, j + 1);
                if (at < i) {
                    System.arraycopy(t, at + 1, t, at + 1 + len, i - at - 1);
                    System.arraycopy(run, 0, t, at + 1, len);
                } else {
                    System.arraycopy(t, j + 1, t, i, at - j);
                    System.arraycopy(run, 0, t, at - len + 1, len);
                }
                improved = true;
            }
        }
        return improved;
    }

    private static void reverse(int[] t, int i, int k) {
        while (i < k) {
            int tmp = t[i];
            t[i++] = t[k];
            t[k--] = tmp;
        }
    }

    /** All pairs up front, by position in the route, so the search itself makes no lookups by name. */
    private static double[][] matrix(Route route, Route.DistanceFn dist) {
        List<String> order = route.order();
        double[][] d = new double[order.size()][order.size()];
        for (int i = 0; i < d.length; i++) {
            for (int j = 0; j < d.length; j++) {
                if (i != j) d[i][j] = dist.distance(order.get(i), order.get(j));
            }
        }
        return d;
    }

    private static int[] identity(int n) {
        int[] t = new int[n];
        for (int i = 0; i < n; i++) t[i] = i;
        return t;
    }

    private static Route reorder(Route route, int[] tour) {
        List<String> order = new ArrayList<>();
        for (int i : tour) order.add(route.order().get(i));
        return new Route(order);
    }

    // --- distance functions --------------------------------------------------

    /** Euclidean distance between node coordinates. O(1) per call. */
    public static Route.DistanceFn straightLineDistance(Graph graph) {
        return (a, b) -> {
            Node na = graph.getNode(a);
            Node nb = graph.getNode(b);
            double dx = na.x - nb.x;
            double dy = na.y - nb.y;
            return Math.sqrt(dx * dx + dy * dy);
        };
    }

    /**
     * True road-network distance via Dijkstra, memoised per source: the first query
     * from a node computes its whole shortest-path tree (O((V+E) log V)); later
     * queries from that node are O(1) lookups. Unreachable pairs return +Inf.
     */
    public static Route.DistanceFn dijkstraDistance(Graph graph) {
        CustomHashMap<String, CustomHashMap<String, Double>> cache = new CustomHashMap<>();
        return (a, b) -> {
            CustomHashMap<String, Double> tree = cache.get(a);
            if (tree == null) {
                tree = Dijkstra.distancesFrom(graph, a);
                cache.put(a, tree);
            }
            return tree.getOrDefault(b, Double.POSITIVE_INFINITY);
        };
    }
}
