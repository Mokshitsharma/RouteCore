package routecore.routing;

import org.junit.jupiter.api.Test;
import routecore.bench.BenchmarkRunner;
import routecore.graph.Graph;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FleetPlannerTest {

    private static final double DAY = 1000;

    private static FleetPlanner.Fleet fleet(int vehicles, double capacity) {
        return new FleetPlanner.Fleet("0", vehicles, capacity, 1, 0, DAY);
    }

    private static Delivery anytime(String node, double demand) {
        return new Delivery(node, node, demand, 0, DAY, 0);
    }

    /** Depot 0 in the middle of a line: 2 and 1 on the left, 3 and 4 on the right. */
    private static Route.DistanceFn line() {
        Graph g = new Graph();
        double[] x = {0, -10, -20, 10, 20};
        for (int i = 0; i < x.length; i++) g.addNode("" + i, x[i], 0);
        return RouteOptimizer.straightLineDistance(g);
    }

    /** Checks everything a dispatcher relies on, without using the planner's own arithmetic. */
    private static void check(FleetPlanner.Fleet f, List<Delivery> work, FleetPlanner.Plan plan, Route.DistanceFn dist) {
        Set<String> seen = new HashSet<>();
        double total = 0;
        assertTrue(plan.trips().size() <= f.vehicles());
        for (FleetPlanner.Trip trip : plan.trips()) {
            double time = f.open(), load = 0, km = 0;
            String at = f.depot();
            for (int i = 0; i < trip.stops().size(); i++) {
                Delivery d = trip.stops().get(i);
                assertTrue(seen.add(d.id()), "visited twice: " + d.id());
                km += dist.distance(at, d.locationId());
                time = Math.max(d.ready(), time + dist.distance(at, d.locationId()) / f.speed());
                assertTrue(time <= d.due() + 1e-6, "late at " + d.id());
                assertEquals(time, trip.arrivals().get(i), 1e-6);
                time += d.service();
                load += d.demand();
                at = d.locationId();
            }
            km += dist.distance(at, f.depot());
            assertTrue(time + dist.distance(at, f.depot()) / f.speed() <= f.close() + 1e-6, "back too late");
            assertTrue(load <= f.capacity() + 1e-6, "overloaded");
            total += km;
        }
        assertEquals(total, plan.distance(), 1e-6);
        assertEquals(work.size(), seen.size() + plan.unserved().size());
    }

    @Test
    void oneVehicleVisitsEverythingWhenItCan() {
        List<Delivery> work = List.of(anytime("1", 1), anytime("2", 1), anytime("3", 1), anytime("4", 1));
        FleetPlanner.Plan plan = FleetPlanner.plan(fleet(3, 10), work, line());
        assertEquals(80, plan.distance(), 1e-9);  // 20 left and back, 20 right and back
        check(fleet(3, 10), work, plan, line());
    }

    @Test
    void capacitySplitsTheWork() {
        List<Delivery> work = List.of(anytime("1", 5), anytime("2", 5), anytime("3", 5), anytime("4", 5));
        FleetPlanner.Plan plan = FleetPlanner.plan(fleet(3, 10), work, line());
        assertEquals(2, plan.trips().size());
        assertEquals(80, plan.distance(), 1e-9);  // one vehicle for each side
        check(fleet(3, 10), work, plan, line());
    }

    @Test
    void timeWindowsDecideTheOrder() {
        List<Delivery> work = List.of(new Delivery("1", "1", 1, 100, 110, 0), new Delivery("2", "2", 1, 0, 30, 0));
        FleetPlanner.Plan plan = FleetPlanner.plan(fleet(1, 10), work, line());
        assertEquals(List.of("2", "1"), plan.trips().get(0).stops().stream().map(Delivery::id).toList());
        assertEquals(List.of(20.0, 100.0), plan.trips().get(0).arrivals());  // waits for the door to open
    }

    @Test
    void impossibleDeliveriesAreReported() {
        List<Delivery> work = List.of(anytime("1", 99), new Delivery("2", "2", 1, 0, 5, 0), anytime("3", 1));
        FleetPlanner.Plan plan = FleetPlanner.plan(fleet(2, 10), work, line());
        assertEquals(List.of("1", "2"), plan.unserved().stream().map(Delivery::id).toList());
    }

    @Test
    void emptyDay() {
        FleetPlanner.Plan plan = FleetPlanner.plan(fleet(2, 10), List.of(), line());
        assertTrue(plan.trips().isEmpty() && plan.unserved().isEmpty());
    }

    @Test
    void randomDaysAreAlwaysValidAndNeverLongerThanNearestFirst() {
        for (int seed = 0; seed < 30; seed++) {
            Random rnd = new Random(seed);
            Graph g = new Graph();
            g.addNode("0", 50, 50);
            List<Delivery> work = new ArrayList<>();
            for (int i = 1; i <= 25; i++) {
                g.addNode("" + i, rnd.nextInt(100), rnd.nextInt(100));
                double ready = rnd.nextInt(500);
                work.add(new Delivery("" + i, "" + i, 1 + rnd.nextInt(9), ready, ready + 100 + rnd.nextInt(300), 5));
            }
            Route.DistanceFn dist = RouteOptimizer.straightLineDistance(g);
            FleetPlanner.Fleet f = fleet(25, 40);
            FleetPlanner.Plan plan = FleetPlanner.plan(f, work, dist), simple = FleetPlanner.nearestFirst(f, work, dist);
            check(f, work, plan, dist);
            check(f, work, simple, dist);
            assertTrue(plan.unserved().isEmpty());
            assertTrue(plan.distance() <= simple.distance() + 1e-6, "seed " + seed);
        }
    }

    @Test
    void findsTheBestKnownPlanForSolomonC101() throws Exception {
        FleetPlanner.Plan plan = BenchmarkRunner.solomon(Path.of("data/solomon/C101.txt"));
        assertEquals(10, plan.trips().size());
        assertEquals(828.94, plan.distance(), 0.01);
    }
}
