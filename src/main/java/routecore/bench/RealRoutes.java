package routecore.bench;

import routecore.datastructures.CustomHashMap;
import routecore.io.Json;
import routecore.routing.Route;
import routecore.routing.RouteOptimizer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

/**
 * RouteCore against real drivers, on routes converted by {@code scripts/amazon_routes.py}.
 * Every order starts at the station, visits each stop once and returns to the station, and
 * is timed with the same matrix. Prints Markdown; see {@code docs/REAL_DATA_EVAL.md}.
 */
public final class RealRoutes {

    /** Sums of the same links in another order can differ in the last bits. */
    private static final double SAME = 1e-6;

    private record Case(String id, String city, String score, List<String> stops, Route driver, Route.DistanceFn time) {
    }

    private record Result(Case route, double driver, double nearest, double routeCore, double millis,
                          double driverOpen, double routeCoreOpen) {
        double change() {
            return 100 * (routeCore / driver - 1);
        }

        boolean success() {
            return routeCore <= driver + SAME;
        }
    }

    private RealRoutes() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) throw new IllegalArgumentException("usage: bench real <folder with converted routes>");
        List<Case> cases = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of(args[0]))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) cases.add(read(f));
        }
        if (cases.isEmpty()) throw new IOException("No routes in " + args[0]);
        // Let the JIT compile first, so that the first routes are not charged for it
        for (int i = 0; i < 5; i++) solve(cases.get(0));
        List<Result> results = new ArrayList<>();
        for (Case c : cases) results.add(solve(c));
        print(results);
    }

    private static Result solve(Case c) {
        String depot = c.stops.get(0);
        List<String> stops = c.stops.subList(1, c.stops.size());
        Route nearest = RouteOptimizer.nearestNeighborRoute(depot, stops, c.time);
        long start = System.nanoTime();
        Route best = RouteOptimizer.optimize(depot, stops, c.time);
        double millis = (System.nanoTime() - start) / 1e6;
        for (Route r : List.of(c.driver, nearest, best)) check(c, r);
        return new Result(c, c.driver.totalDistance(c.time), nearest.totalDistance(c.time), best.totalDistance(c.time),
                millis, withoutReturn(c, c.driver), withoutReturn(c, best));
    }

    /** Same start, same end, every stop exactly once. */
    private static void check(Case c, Route r) {
        List<String> order = r.order();
        boolean ok = order.size() == c.stops.size() + 1
                && order.get(0).equals(c.stops.get(0)) && order.get(order.size() - 1).equals(c.stops.get(0))
                && new LinkedHashSet<>(order).equals(new LinkedHashSet<>(c.stops));
        if (!ok) throw new IllegalStateException("Not a complete route: " + c.id);
    }

    private static double withoutReturn(Case c, Route r) {
        List<String> order = r.order();
        return r.totalDistance(c.time) - c.time.distance(order.get(order.size() - 2), order.get(order.size() - 1));
    }

    private static Case read(Path file) throws IOException {
        Map<String, Object> m = Json.parseObject(Files.readString(file));
        List<String> stops = strings(m.get("stops"));
        List<String> driver = strings(m.get("driver"));
        driver.add(driver.get(0));
        CustomHashMap<String, Integer> index = new CustomHashMap<>();
        for (int i = 0; i < stops.size(); i++) index.put(stops.get(i), i);
        List<?> rows = (List<?>) m.get("seconds");
        double[][] seconds = new double[stops.size()][stops.size()];
        for (int i = 0; i < stops.size(); i++) {
            for (int j = 0; j < stops.size(); j++) seconds[i][j] = (Double) ((List<?>) rows.get(i)).get(j);
        }
        return new Case(Json.str(m, "id"), Json.str(m, "city"), Json.str(m, "score"), stops, new Route(driver),
                (a, b) -> seconds[index.get(a)][index.get(b)]);
    }

    private static List<String> strings(Object list) {
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) list) out.add((String) o);
        return out;
    }

    // --- report ------------------------------------------------------------------

    private static void print(List<Result> all) {
        int n = all.size();
        line("| Compared with the driver's order | Equal or lower | Rate | 95%% interval | Median difference | 95%% interval |");
        line("|---|---:|---:|---:|---:|---:|");
        row("RouteCore", all, r -> r.routeCore, r -> r.driver);
        row("Nearest neighbour", all, r -> r.nearest, r -> r.driver);
        row("RouteCore, without the drive back", all, r -> r.routeCoreOpen, r -> r.driverOpen);
        line("");
        line("Total hours over %d routes: driver %.1f, nearest neighbour %.1f, RouteCore %.1f", n,
                sum(all, r -> r.driver) / 3600, sum(all, r -> r.nearest) / 3600, sum(all, r -> r.routeCore) / 3600);
        double[] ms = sorted(all, r -> r.millis);
        line("");
        line("Solve time per route: median %.1f ms, 95th percentile %.1f ms, slowest %.1f ms",
                median(ms), ms[(int) Math.ceil(0.95 * n) - 1], ms[n - 1]);
        groups("City", all, r -> r.route.city);
        groups("Amazon's route score", all, r -> r.route.score);

        line("");
        line("| Worst routes | City | Score | Stops | Driver (min) | Nearest (min) | RouteCore (min) | Difference | Target met |");
        line("|---|---|---|---:|---:|---:|---:|---:|---|");
        all.stream().sorted(Comparator.comparingDouble(Result::change).reversed()).limit(10).forEach(r ->
                line("| `%s` | %s | %s | %d | %.1f | %.1f | %.1f | %+.2f%% | %s |", r.route.id.substring(8), r.route.city,
                        r.route.score, r.route.stops.size() - 1, r.driver / 60, r.nearest / 60, r.routeCore / 60,
                        r.change(), r.success() ? "yes" : "NO"));
        line("");
        long ok = all.stream().filter(Result::success).count();
        line("Target: at least 90%% of routes equal to or lower than the driver. Result: %d of %d = %.1f%%. %s",
                ok, n, 100.0 * ok / n, 10 * ok >= 9L * n ? "PASS" : "FAIL");
    }

    private static void row(String name, List<Result> all, ToDoubleFunction<Result> ours, ToDoubleFunction<Result> driver) {
        int n = all.size();
        long ok = all.stream().filter(r -> ours.applyAsDouble(r) <= driver.applyAsDouble(r) + SAME).count();
        double[] w = wilson(ok, n);
        double[] diff = sorted(all, r -> 100 * (ours.applyAsDouble(r) / driver.applyAsDouble(r) - 1));
        // Distribution-free interval for a median: the values at these ranks
        double half = 1.96 * Math.sqrt(n) / 2;
        double low = diff[Math.max(0, (int) Math.floor(n / 2.0 - half) - 1)];
        double high = diff[Math.min(n - 1, (int) Math.ceil(n / 2.0 + half))];
        line("| %s | %d of %d | %.1f%% | %.1f%% to %.1f%% | %+.1f%% | %+.1f%% to %+.1f%% |",
                name, ok, n, 100.0 * ok / n, 100 * w[0], 100 * w[1], median(diff), low, high);
    }

    private static void groups(String title, List<Result> all, java.util.function.Function<Result, String> by) {
        line("");
        line("| %s | Equal or lower | 95%% interval | Median difference |", title);
        line("|---|---:|---:|---:|");
        for (String g : all.stream().map(by).distinct().sorted().toList()) {
            List<Result> part = all.stream().filter(r -> by.apply(r).equals(g)).toList();
            long ok = part.stream().filter(Result::success).count();
            double[] w = wilson(ok, part.size());
            line("| %s | %d of %d | %.1f%% to %.1f%% | %+.1f%% |", g, ok, part.size(), 100 * w[0], 100 * w[1],
                    median(sorted(part, Result::change)));
        }
    }

    /** Wilson's 95% interval for a proportion. */
    static double[] wilson(long ok, int n) {
        double z = 1.96, p = (double) ok / n, z2 = z * z / n;
        double mid = p + z2 / 2, half = z * Math.sqrt(p * (1 - p) / n + z2 / (4 * n));
        return new double[]{(mid - half) / (1 + z2), (mid + half) / (1 + z2)};
    }

    private static double sum(List<Result> all, ToDoubleFunction<Result> f) {
        return all.stream().mapToDouble(f).sum();
    }

    private static double[] sorted(List<Result> all, ToDoubleFunction<Result> f) {
        return all.stream().mapToDouble(f).sorted().toArray();
    }

    private static double median(double[] sorted) {
        int n = sorted.length;
        return n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2;
    }

    private static void line(String format, Object... args) {
        System.out.println(String.format(Locale.ROOT, format, args));
    }
}
