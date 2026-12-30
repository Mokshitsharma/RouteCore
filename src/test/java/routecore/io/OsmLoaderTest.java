package routecore.io;

import org.junit.jupiter.api.Test;
import routecore.graph.AStar;
import routecore.graph.Dijkstra;
import routecore.graph.Graph;
import routecore.graph.Heuristic;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class OsmLoaderTest {

    private static Graph load(String ways) {
        return OsmLoader.fromOverpass(Json.parseObject("""
                {"elements":[
                 {"type":"node","id":1,"lat":22.70,"lon":75.80},{"type":"node","id":2,"lat":22.71,"lon":75.80},
                 {"type":"node","id":3,"lat":22.71,"lon":75.81},{"type":"node","id":4,"lat":22.72,"lon":75.81},
                 %s]}""".formatted(ways)));
    }

    @Test
    void lengthsAreMetresAndDeadEndsOfOneWaysAreLeftOut() {
        Graph g = load("""
                {"type":"way","id":9,"nodes":[1,2,3],"tags":{"highway":"primary"}},
                {"type":"way","id":8,"nodes":[3,4],"tags":{"highway":"primary","oneway":"yes"}}""");
        assertEquals(3, g.nodeCount());  // node 4 can be entered but never left
        assertEquals(1112, Dijkstra.shortestPath(g, "1", "2").cost(), 1);
    }

    @Test
    void oneWayStreetsAreRespected() {
        Graph g = load("""
                {"type":"way","id":9,"nodes":[1,2,3],"tags":{"highway":"primary","oneway":"yes"}},
                {"type":"way","id":8,"nodes":[1,3],"tags":{"highway":"primary","oneway":"-1"}}""");
        assertEquals(List.of("1", "2", "3"), Dijkstra.shortestPath(g, "1", "3").nodes());
        assertEquals(List.of("3", "1"), Dijkstra.shortestPath(g, "3", "1").nodes());
    }

    @Test
    void indoreIsFullyConnectedAndAStarFindsTheSameRoutes() throws Exception {
        Graph g = GraphLoader.fromJson(Path.of("data/indore_roads.json"));
        List<String> ids = g.nodeIds();
        assertTrue(ids.size() > 10_000);
        assertEquals(ids.size(), Dijkstra.distancesFrom(g, ids.get(0)).size());
        Random rnd = new Random(1);
        for (int i = 0; i < 40; i++) {
            String a = ids.get(rnd.nextInt(ids.size())), b = ids.get(rnd.nextInt(ids.size()));
            assertEquals(Dijkstra.shortestPath(g, a, b).cost(), AStar.shortestPath(g, a, b, Heuristic.HAVERSINE).cost(), 1e-6);
        }
    }

    @Test
    void placesSnapToTheNearestRoad() throws Exception {
        Graph g = GraphLoader.fromJson(Path.of("data/indore_roads.json"));
        String id = GraphLoader.locator(g).apply("22.7196;75.8577");
        double metres = Heuristic.HAVERSINE.estimate(g.getNode(id), new routecore.graph.Node("x", 75.8577, 22.7196));
        for (String other : g.nodeIds()) {
            assertTrue(Heuristic.HAVERSINE.estimate(g.getNode(other), new routecore.graph.Node("x", 75.8577, 22.7196)) >= metres - 0.5);
        }
        assertEquals("A", GraphLoader.locator(g).apply("A"));
    }
}
