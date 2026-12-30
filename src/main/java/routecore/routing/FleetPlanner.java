package routecore.routing;

import java.util.ArrayList;
import java.util.List;

/**
 * Plans a whole fleet: which vehicle visits which delivery, and in what order, so that
 * no vehicle is overloaded and every delivery starts inside its time window (the
 * <i>vehicle routing problem with time windows</i>).
 *
 * <h2>1. Construction: Solomon's insertion heuristic</h2>
 * Open a route with a hard delivery (far away, or due early). Then keep inserting the
 * delivery that gains most from riding along, at its cheapest feasible position. Open
 * the next route when nothing fits. Several parameter settings are tried and the best
 * plan wins, because no single setting suits every map.
 *
 * <h2>2. Improvement: local search</h2>
 * Repeat until nothing helps: <b>relocate</b> one delivery, <b>swap</b> two deliveries,
 * <b>exchange tails</b> of two routes, <b>reverse</b> a segment (2-opt). Each move is
 * kept only when the plan stays feasible and gets shorter.
 *
 * <p>The problem is NP-hard, so this gives a good plan and not a proven best one.
 * Complexity: O(n^2) candidate moves per improvement pass, each checked in O(route length).
 */
public final class FleetPlanner {

    /** The fleet: identical vehicles that start at the depot at {@code open} and are back by {@code close}. */
    public record Fleet(String depot, int vehicles, double capacity, double speed, double open, double close) {
    }

    /** One vehicle's trip. {@code arrivals} are the times service starts. */
    public record Trip(List<Delivery> stops, List<Double> arrivals, double distance, double load, double back) {
    }

    public record Plan(List<Trip> trips, List<Delivery> unserved, double distance) {
    }

    private static final double EPS = 1e-7;

    private final Fleet fleet;
    private final Delivery[] stops;  // 1..n; 0 is the depot
    private final double[][] d;

    private FleetPlanner(Fleet fleet, List<Delivery> deliveries, Route.DistanceFn dist) {
        this.fleet = fleet;
        int n = deliveries.size() + 1;
        stops = new Delivery[n];
        stops[0] = new Delivery("depot", fleet.depot, 0, fleet.open, fleet.close, 0);
        for (int i = 1; i < n; i++) stops[i] = deliveries.get(i - 1);
        d = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (i != j) d[i][j] = dist.distance(stops[i].locationId(), stops[j].locationId());
            }
        }
    }

    public static Plan plan(Fleet fleet, List<Delivery> deliveries, Route.DistanceFn dist) {
        FleetPlanner p = new FleetPlanner(fleet, deliveries, dist);
        List<List<Integer>> best = null;
        for (boolean farFirst : new boolean[]{true, false}) {
            for (double timeWeight : new double[]{0, 0.5, 1}) {
                for (double depotGain : new double[]{1, 2}) {
                    List<List<Integer>> routes = p.construct(farFirst, timeWeight, depotGain);
                    p.improve(routes);
                    if (best == null || p.better(routes, best)) best = routes;
                }
            }
        }
        return p.describe(best);
    }

    /** The simple way to dispatch: each vehicle always drives to the closest delivery it can still make. */
    public static Plan nearestFirst(Fleet fleet, List<Delivery> deliveries, Route.DistanceFn dist) {
        FleetPlanner p = new FleetPlanner(fleet, deliveries, dist);
        List<Integer> open = p.all();
        List<List<Integer>> routes = new ArrayList<>();
        while (!open.isEmpty() && routes.size() < fleet.vehicles) {
            List<Integer> route = new ArrayList<>();
            while (true) {
                int last = route.isEmpty() ? 0 : route.get(route.size() - 1);
                Integer next = null;
                for (Integer c : open) {
                    if (next != null && p.d[last][c] >= p.d[last][next]) continue;
                    route.add(c);
                    if (p.feasible(route)) next = c;
                    route.remove(route.size() - 1);
                }
                if (next == null) break;
                route.add(next);
                open.remove(next);
            }
            if (route.isEmpty()) break;
            routes.add(route);
        }
        return p.describe(routes);
    }

    // --- construction ----------------------------------------------------------

    private List<Integer> all() {
        List<Integer> out = new ArrayList<>();
        for (int i = 1; i < stops.length; i++) out.add(i);
        return out;
    }

    private List<List<Integer>> construct(boolean farFirst, double timeWeight, double depotGain) {
        List<Integer> open = all();
        open.removeIf(c -> !feasible(List.of(c)));  // no vehicle can ever serve it
        List<List<Integer>> routes = new ArrayList<>();
        while (!open.isEmpty() && routes.size() < fleet.vehicles) {
            Integer seed = open.get(0);
            for (Integer c : open) {
                if (farFirst ? d[0][c] > d[0][seed] : stops[c].due() < stops[seed].due()) seed = c;
            }
            List<Integer> route = new ArrayList<>(List.of(seed));
            open.remove(seed);

            while (true) {
                double bestGain = Double.NEGATIVE_INFINITY;
                Integer pick = null;
                int at = 0;
                double end = endTime(route);
                for (Integer c : open) {
                    double cheapest = Double.POSITIVE_INFINITY;
                    int where = -1;
                    for (int i = 0; i <= route.size(); i++) {
                        double extra = extra(route, c, i);
                        route.add(i, c);
                        double time = endTime(route);
                        route.remove(i);
                        if (time == Double.POSITIVE_INFINITY) continue;
                        double cost = (1 - timeWeight) * extra + timeWeight * (time - end) * fleet.speed;
                        if (cost < cheapest) {
                            cheapest = cost;
                            where = i;
                        }
                    }
                    if (where >= 0 && depotGain * d[0][c] - cheapest > bestGain) {
                        bestGain = depotGain * d[0][c] - cheapest;
                        pick = c;
                        at = where;
                    }
                }
                if (pick == null) break;
                route.add(at, pick);
                open.remove(pick);
            }
            routes.add(route);
        }
        return routes;
    }

    // --- improvement -----------------------------------------------------------

    private void improve(List<List<Integer>> routes) {
        boolean improved = true;
        while (improved) {
            improved = relocate(routes) | swap(routes) | exchangeTails(routes) | reverse(routes);
            routes.removeIf(List::isEmpty);
        }
    }

    private boolean relocate(List<List<Integer>> routes) {
        boolean any = false;
        for (List<Integer> from : routes) {
            for (int i = 0; i < from.size(); i++) {
                Integer c = from.remove(i);
                double saved = extra(from, c, i);
                List<Integer> target = null;
                int at = 0;
                double cheapest = saved - EPS;
                for (List<Integer> to : routes) {
                    for (int j = 0; j <= to.size(); j++) {
                        double cost = extra(to, c, j);
                        if (cost >= cheapest) continue;
                        to.add(j, c);
                        if (feasible(to)) {
                            cheapest = cost;
                            target = to;
                            at = j;
                        }
                        to.remove(j);
                    }
                }
                if (target == null) {
                    from.add(i, c);
                } else {
                    target.add(at, c);
                    any = true;
                }
            }
        }
        return any;
    }

    private boolean swap(List<List<Integer>> routes) {
        boolean any = false;
        for (int a = 0; a < routes.size(); a++) {
            for (int b = a; b < routes.size(); b++) {
                List<Integer> r = routes.get(a), s = routes.get(b);
                for (int i = 0; i < r.size(); i++) {
                    for (int j = a == b ? i + 1 : 0; j < s.size(); j++) {
                        any |= keepIfShorter(r, s, i, j);
                    }
                }
            }
        }
        return any;
    }

    private boolean keepIfShorter(List<Integer> r, List<Integer> s, int i, int j) {
        double before = r == s ? length(r) : length(r) + length(s);
        Integer x = r.get(i), y = s.get(j);
        r.set(i, y);
        s.set(j, x);
        double now = r == s ? length(r) : length(r) + length(s);
        if (now < before - EPS && feasible(r) && feasible(s)) {
            return true;
        }
        s.set(j, y);
        r.set(i, x);
        return false;
    }

    private boolean exchangeTails(List<List<Integer>> routes) {
        boolean any = false;
        for (int a = 0; a < routes.size(); a++) {
            for (int b = a + 1; b < routes.size(); b++) {
                for (int i = 0; i <= routes.get(a).size(); i++) {
                    for (int j = 0; j <= routes.get(b).size(); j++) {
                        List<Integer> r = routes.get(a), s = routes.get(b);
                        if (i > r.size()) break;
                        int r1 = i == 0 ? 0 : r.get(i - 1), r2 = i == r.size() ? 0 : r.get(i);
                        int s1 = j == 0 ? 0 : s.get(j - 1), s2 = j == s.size() ? 0 : s.get(j);
                        if (d[r1][s2] + d[s1][r2] >= d[r1][r2] + d[s1][s2] - EPS) continue;
                        List<Integer> x = new ArrayList<>(r.subList(0, i));
                        x.addAll(s.subList(j, s.size()));
                        List<Integer> y = new ArrayList<>(s.subList(0, j));
                        y.addAll(r.subList(i, r.size()));
                        if (!feasible(x) || !feasible(y)) continue;
                        routes.set(a, x);
                        routes.set(b, y);
                        any = true;
                    }
                }
            }
        }
        return any;
    }

    private boolean reverse(List<List<Integer>> routes) {
        boolean any = false;
        for (int a = 0; a < routes.size(); a++) {
            for (int i = 0; i < routes.get(a).size(); i++) {
                for (int k = i + 1; k < routes.get(a).size(); k++) {
                    List<Integer> r = routes.get(a);
                    List<Integer> turned = new ArrayList<>(r);
                    for (int m = i; m <= k; m++) turned.set(m, r.get(i + k - m));
                    // One-way streets: the whole length is compared, not only the two changed links
                    if (length(turned) < length(r) - EPS && feasible(turned)) {
                        routes.set(a, turned);
                        any = true;
                    }
                }
            }
        }
        return any;
    }

    // --- measuring -------------------------------------------------------------

    private double extra(List<Integer> route, int c, int at) {
        int before = at == 0 ? 0 : route.get(at - 1);
        int after = at == route.size() ? 0 : route.get(at);
        return d[before][c] + d[c][after] - d[before][after];
    }

    private double length(List<Integer> route) {
        double sum = 0;
        int last = 0;
        for (int c : route) {
            sum += d[last][c];
            last = c;
        }
        return sum + d[last][0];
    }

    private boolean feasible(List<Integer> route) {
        return endTime(route) < Double.POSITIVE_INFINITY;
    }

    /** When the vehicle is back at the depot, or infinity when it is overloaded or late somewhere. */
    private double endTime(List<Integer> route) {
        double time = fleet.open, load = 0;
        int last = 0;
        for (int c : route) {
            load += stops[c].demand();
            time = Math.max(time + d[last][c] / fleet.speed, stops[c].ready());
            if (load > fleet.capacity + EPS || time > stops[c].due() + EPS) return Double.POSITIVE_INFINITY;
            time += stops[c].service();
            last = c;
        }
        time += d[last][0] / fleet.speed;
        return time > fleet.close + EPS ? Double.POSITIVE_INFINITY : time;
    }

    private boolean better(List<List<Integer>> a, List<List<Integer>> b) {
        int served = a.stream().mapToInt(List::size).sum() - b.stream().mapToInt(List::size).sum();
        if (served != 0) return served > 0;
        return a.stream().mapToDouble(this::length).sum() < b.stream().mapToDouble(this::length).sum();
    }

    private Plan describe(List<List<Integer>> routes) {
        List<Trip> trips = new ArrayList<>();
        boolean[] served = new boolean[stops.length];
        double total = 0;
        for (List<Integer> route : routes) {
            List<Delivery> order = new ArrayList<>();
            List<Double> arrivals = new ArrayList<>();
            double time = fleet.open, load = 0;
            int last = 0;
            for (int c : route) {
                time = Math.max(time + d[last][c] / fleet.speed, stops[c].ready());
                order.add(stops[c]);
                arrivals.add(time);
                time += stops[c].service();
                load += stops[c].demand();
                served[c] = true;
                last = c;
            }
            trips.add(new Trip(order, arrivals, length(route), load, endTime(route)));
            total += length(route);
        }
        List<Delivery> unserved = new ArrayList<>();
        for (int i = 1; i < stops.length; i++) {
            if (!served[i]) unserved.add(stops[i]);
        }
        return new Plan(trips, unserved, total);
    }
}
