<!-- readme-refresh 2026-11 -->
<div align="center">

# 🗺️ RouteCore

**Route optimisation and fleet scheduling in Java, built from scratch**

<img src="https://img.shields.io/badge/Java-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java" />

</div>

<!-- headline -->
- Plans a delivery fleet with vehicle capacity and time windows: **33% less driving** than nearest-first dispatch, over 10 days of 60 deliveries on the real roads of Indore
- Finds the **best-known plan** for Solomon's C101 problem (100 customers, 10 vehicles) in about a second
- On 200 real Amazon delivery routes, matched or beat the driver's order on travel time **every time** (median 10.5% less; time windows and parking not modelled): [report](docs/REAL_DATA_EVAL.md)
- Nearest-driver search **over 400x faster** than brute force at 100,000 points
- **62 of 62** tests pass; **zero** runtime dependencies

[**Research notes**](docs/RESEARCH_NOTES.md)
<!-- /headline -->

## Tested on real data

200 real Amazon delivery routes. Travel time was **equal to or shorter than the driver's order on all 200**
(95% interval 98.1 to 100%), with a median of **10.5% less** (9.7 to 11.4%). Parking, time windows and building access were not modelled.

[Full report](docs/REAL_DATA_EVAL.md)

## Problem statement

Delivery and fleet companies must answer the same questions every day: what is the shortest route, which
driver is nearest, and in what order should jobs run. Libraries hide how this works, and interviews test
whether you understand the data structures underneath.

## Solution

RouteCore builds the whole stack by hand in Java: its own hash map, min-heap, k-d tree and graph, then
Dijkstra, A*, route optimisation and a fleet planner on top, with tests against `java.util` references, published test
problems and real OpenStreetMap roads.

## ✨ Highlights

- **Fleet planner**: which vehicle takes which delivery, in what order, without overloading or arriving late
- **Real roads**: reads OpenStreetMap data, respects one-way streets, and draws the plan as a [map](docs/indore_plan.geojson)
- **Shortest paths**: Dijkstra and A*; on Indore's roads A* does 4x less work for the same route
- **Hand-built** hash map, min-heap with decrease-key, k-d tree and JSON parser

## Fleet planning

```bash
mvn -q compile
java -cp target/classes routecore.Main plan data/indore_roads.json data/indore_deliveries.csv "22.7196;75.8577" 6 60 20 plan.geojson
```

40 deliveries, up to 6 vehicles with room for 60 parcels, 20 km/h:

```
Total: 66.0 km, 40 of 40 deliveries, 4 vehicles
Nearest-first dispatch: 92.7 km, 40 deliveries, 4 vehicles
```

It builds routes with Solomon's insertion heuristic, then improves them with local search (relocate, swap, exchange
tails, 2-opt) until no move helps.

**Published problems** (Solomon 1987, 100 customers; `bench solomon`):

| Problem | RouteCore | Best known |
|---|---|---|
| C101 | **828.94**, 10 vehicles | 828.94, 10 vehicles |
| R101 | 1,671.56, 20 vehicles | 1,650.80, 19 vehicles |
| RC101 | 1,667.20, 16 vehicles | 1,696.94, 14 vehicles |

The best-known plans use the fewest vehicles first; RouteCore minimises the distance.

**Real roads** (`bench fleet`, `bench roads`): 25,149 junctions and road points in central Indore.

| Measure | Simple way | RouteCore |
|---|---|---|
| 10 days of 60 deliveries with time windows | 1,389.9 km (nearest first) | **926.3 km** |
| Nodes searched for one trip, average of 500 | 12,523 (Dijkstra) | **3,095** (A*), same route length |

<!-- body -->
A **route-optimization and fleet-scheduling engine built from scratch in Java** — no
routing libraries (no OSRM, no Maps API), and no `java.util.PriorityQueue` or `HashMap`
in the core. Every data structure and algorithm is hand-built, unit-tested in isolation
against a `java.util` reference, and annotated with its Big-O. 

**Implemented from scratch:** binary min-heap with true O(log n) decrease-key ·
separately-chained hash map with load-factor resize · 2-D k-d tree (NN + k-NN) ·
adjacency-list graph · Dijkstra · A\* (Euclidean / Haversine heuristics) ·
nearest-neighbour + 2-opt route optimiser · fleet planner with capacities and time windows · OpenStreetMap loader · min-heap job scheduler · recursive-descent
JSON parser.

**Verified:** 62 / 62 unit tests passing across 11 suites, on every push.

### Benchmarks

Produced by `java -cp target/classes routecore.Main bench`:

**K-d tree nearest-neighbour vs brute-force linear scan** (2,000 queries per size, answers verified identical)

| N | brute (ms) | k-d tree (ms) | speedup | answers match |
|---:|---:|---:|---:|:--:|
| 100 | 17.92 | 7.68 | 2.3x | yes |
| 1,000 | 25.31 | 1.52 | 16.7x | yes |
| 10,000 | 48.15 | 1.62 | 29.7x | yes |
| 100,000 | 1601.66 | 3.92 | **408.2x** | yes |

_Small-N timings are JIT-warm-up-dominated and noisy; the N = 100,000 row is the load-bearing evidence for the O(n) → O(log n) curve._

**A\* (Euclidean heuristic) vs Dijkstra** — nodes expanded to find the same-cost shortest path

| grid | nodes | Dijkstra expanded | A\* expanded | less work | same cost |
|---:|---:|---:|---:|---:|:--:|
| 20×20 | 400 | 400 | 20 | 20.0x | yes |
| 50×50 | 2,500 | 2,500 | 50 | 50.0x | yes |
| 100×100 | 10,000 | 10,000 | 100 | 100.0x | yes |
| 200×200 | 40,000 | 40,000 | 200 | 200.0x | yes |

_These are **best-case** numbers: an open, obstacle-free grid with a tight Euclidean
heuristic, where A\* expands only the straight-line corridor (`≈ grid side`) while
Dijkstra expands the whole `side²` lattice — so the ratio equals the grid side by
construction. With walls, one-way segments, or turn penalties the heuristic gets misled
and the advantage narrows toward a small constant (typically 2–10x on real road
networks). A\* is never worse than Dijkstra in expansions given an admissible heuristic._

Full write-up, including the exact `mvn test` output and engineering-decision rationale:
[`docs/RESULTS.md`](docs/RESULTS.md).

### How to run

```bash
# prerequisites: JDK 17+ and Maven on PATH

mvn clean test                                   # run all 11 suites, 62 tests
mvn -q compile                                   # compile to target/classes

java -cp target/classes routecore.Main bench     # all benchmark tables

# individual module demos
java -cp target/classes routecore.Main dijkstra data/sample_graph.json A J
java -cp target/classes routecore.Main astar    data/sample_graph.json A J euclidean
java -cp target/classes routecore.Main nn       data/sample_graph.json 5 5 3
java -cp target/classes routecore.Main route    data/sample_graph.json A C,F,H,J,E road
java -cp target/classes routecore.Main schedule data/sample_graph.json data/sample_jobs.csv A,H
```

Or run the CLI through Maven without managing the classpath:

```bash
mvn -q compile exec:java -Dexec.args="dijkstra data/sample_graph.json A J"
mvn -q compile exec:java -Dexec.args="bench all"
```

---

## Project reference (detailed)

A route-optimization and fleet-scheduling engine built **from scratch** in Java — no
routing libraries, no `java.util.PriorityQueue` or `HashMap` in the core. Every data
structure and algorithm is hand-rolled and unit-tested, with a Big-O rationale in a
comment block above it. 

## What's inside

| Module | File | Core idea | Complexity |
|---|---|---|---|
| Custom hash map | `datastructures/CustomHashMap.java` | separate chaining, hash mixing, load-factor resize | O(1) avg put/get/remove |
| Binary min-heap | `datastructures/MinHeap.java` | array heap + position index for real `decreaseKey` | O(log n) insert/extract/decreaseKey |
| k-d tree | `datastructures/KDTree.java` | 2-D spatial index, branch-and-bound NN search | O(log n) avg NN / kNN |
| Graph | `graph/Graph.java` | adjacency list over `CustomHashMap` | O(V+E) space |
| Dijkstra | `graph/Dijkstra.java` | heap frontier + `decreaseKey`, early exit | O((V+E) log V) |
| A* | `graph/AStar.java` | Dijkstra + admissible heuristic (Euclidean / Haversine) | O((V+E) log V), fewer expansions |
| Route optimizer | `routing/RouteOptimizer.java` | nearest-neighbour construction + 2-opt local search | O(n²) per 2-opt pass |
| Fleet planner | `routing/FleetPlanner.java` | insertion heuristic + local search, capacity and time windows | O(n²) moves per pass |
| OpenStreetMap roads | `io/OsmLoader.java` | one-way streets, largest strongly connected part | O(V+E) |
| Job scheduler | `routing/JobScheduler.java` | min-heap priority dispatch + greedy vehicle assignment | O(log n) per job |
| JSON reader | `io/Json.java` | ~120-line recursive-descent parser (zero deps) | — |
| Benchmarks | `bench/BenchmarkRunner.java` | KD-tree vs brute force, A* vs Dijkstra | prints tables |

## Build & test

```
mvn test           # run every module's unit suite
mvn -q compile      # compile only
```

## Run the CLI

```
mvn -q compile exec:java -Dexec.args="dijkstra data/sample_graph.json A J"
mvn -q compile exec:java -Dexec.args="astar    data/sample_graph.json A J euclidean"
mvn -q compile exec:java -Dexec.args="nn       data/sample_graph.json 5 5 3"
mvn -q compile exec:java -Dexec.args="route    data/sample_graph.json A C,F,H,J,E road"
mvn -q compile exec:java -Dexec.args="schedule data/sample_graph.json data/sample_jobs.csv A,H"
mvn -q compile exec:java -Dexec.args="bench    all"
```

## Interview talking points (short version)

- **Why a binary heap for Dijkstra?** balances O(1)-min vs O(1)-insert into O(log n) both,
  giving O((V+E) log V) on sparse road graphs vs O(V²+E) for the array version.
- **Real `decreaseKey`, not lazy deletion:** a side index `element → heap slot` keeps the
  heap at O(V) entries instead of letting it grow to O(E).
- **k-d tree NN = DFS + branch-and-bound:** only cross the splitting plane when
  `|q[axis] − node[axis]| < bestDistanceSoFar`; skip `sqrt` by comparing squared distances.
- **A* = Dijkstra ordered by `g + h`:** with an admissible `h` the path stays optimal but
  the search aims at the goal — the benchmark shows the expansion-count drop.
- **TSP is NP-hard:** nearest-neighbour gives a fast ~25%-over tour; 2-opt local search
  removes crossings and recovers most of the gap in O(n²) per pass.

## Project layout

```
src/main/java/routecore/
  datastructures/  MinHeap, CustomHashMap, KDTree
  graph/           Graph, Node, Edge, Path, Dijkstra, AStar, Heuristic
  routing/         RouteOptimizer, FleetPlanner, JobScheduler, Route, Job, Delivery, Vehicle
  io/              Json, GraphLoader, OsmLoader, GeoJson
  bench/           BenchmarkRunner
  Main.java        CLI entry point
src/test/java/routecore/   one suite per module
data/                      sample graph and jobs, Indore roads and deliveries, Solomon problems
```

## Architecture

```
io (JSON parser, CSV) -> graph (adjacency list) -> routing (Dijkstra, A*, NN + 2-opt)
datastructures (hash map, min-heap with decrease-key, k-d tree) used by graph, routing and the scheduler
bench (benchmarks) ; Main.java (CLI)
```

## Tech stack

Java 17, Maven, JUnit. No runtime dependencies.

## License

[MIT](LICENSE) © 2026 Mokshit Sharma. The road data in `data/indore_roads.json` and `docs/indore_plan.geojson` is
© OpenStreetMap contributors, under the [Open Database License](https://www.openstreetmap.org/copyright).

---

<div align="center"><sub>Built by <a href="https://github.com/Mokshitsharma">Mokshit Sharma</a> · <a href="https://mokshitsharma27.vercel.app/">Portfolio</a> · <a href="https://www.linkedin.com/in/mokshit-sharma-75b5ab305">LinkedIn</a></sub></div>

<!-- 8-layer -->
