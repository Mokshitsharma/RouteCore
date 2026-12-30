# RouteCore on real delivery routes

**Target:** total travel time equal to or lower than the driver's actual order on at least 90% of 200 final routes.
**Result: 200 of 200 (100%, 95% interval 98.1% to 100%). Pass.** The median route takes 10.5% less travel time.

**This does not prove that RouteCore beats the drivers.** Drivers also handle parking, delivery time windows, building
access and customer habits. RouteCore was given none of that here, only travel times between stops.
A driver may choose a longer order for good reasons. The result says that RouteCore finds short orders, not that
those orders could be driven as they are. Time windows were not checked, so the number of deliveries that these orders
would make late is unknown.

## Final results

One run on the 200 final routes, after the code was frozen in commit `2e4bbc1`.
"Difference" is travel time against the driver: negative is shorter.

| Compared with the driver's order | Equal or lower | Rate | 95% interval | Median difference | 95% interval |
|---|---:|---:|---:|---:|---:|
| RouteCore | 200 of 200 | 100.0% | 98.1% to 100.0% | -10.5% | -11.4% to -9.7% |
| Nearest neighbour | 59 of 200 | 29.5% | 23.6% to 36.2% | +3.0% | +1.9% to +4.0% |
| RouteCore, without the drive back | 200 of 200 | 100.0% | 98.1% to 100.0% | -11.4% | -12.1% to -10.4% |

Total hours over 200 routes: driver 730.4, nearest neighbour 751.3, RouteCore 650.0

Solve time per route: median 225.4 ms, 95th percentile 410.5 ms, slowest 557.9 ms

| City | Equal or lower | 95% interval | Median difference |
|---|---:|---:|---:|
| Austin | 40 of 40 | 91.2% to 100.0% | -11.2% |
| Boston | 40 of 40 | 91.2% to 100.0% | -9.3% |
| Chicago | 40 of 40 | 91.2% to 100.0% | -11.5% |
| Los Angeles | 40 of 40 | 91.2% to 100.0% | -11.1% |
| Seattle | 40 of 40 | 91.2% to 100.0% | -8.8% |

| Amazon's route score | Equal or lower | 95% interval | Median difference |
|---|---:|---:|---:|
| High | 88 of 88 | 95.8% to 100.0% | -11.0% |
| Low | 3 of 3 | 43.8% to 100.0% | -15.1% |
| Medium | 109 of 109 | 96.6% to 100.0% | -9.9% |

## The 10 worst routes

No final route missed the target, so there are no failures to list. These are the 10 where RouteCore gained least.

| Worst routes | City | Score | Stops | Driver (min) | Nearest (min) | RouteCore (min) | Difference | Target met |
|---|---|---|---:|---:|---:|---:|---:|---|
| `c1a05147-caca-4dd6-b6a1-0a786f33d843` | Seattle | High | 127 | 233.1 | 252.3 | 227.9 | -2.20% | yes |
| `3785c6b6-cf11-4c01-8499-497fc3e59bb3` | Seattle | Medium | 127 | 202.7 | 233.3 | 195.6 | -3.50% | yes |
| `6b8cafe3-2e69-4322-b2a3-1035a52d7f9e` | Boston | High | 124 | 242.0 | 263.7 | 233.1 | -3.68% | yes |
| `66180473-1535-4cb3-a894-445075528aaa` | Austin | Medium | 154 | 248.5 | 272.8 | 239.0 | -3.83% | yes |
| `4295ab5a-c8ab-4823-9115-f5f409368705` | Seattle | High | 143 | 211.0 | 228.6 | 201.4 | -4.53% | yes |
| `869774de-96b7-46e7-9a5a-5aca5ca84504` | Seattle | Medium | 173 | 207.4 | 223.7 | 198.0 | -4.55% | yes |
| `f926f8d6-4865-4ce9-adbb-0a8ef3aa352c` | Austin | Medium | 126 | 283.1 | 304.8 | 269.6 | -4.78% | yes |
| `d94b8b00-76fd-438f-8410-62ed673a2baf` | Boston | Medium | 176 | 254.9 | 280.8 | 242.7 | -4.82% | yes |
| `88a17a4d-9538-46ab-bcb5-04356801e50b` | Los Angeles | Medium | 153 | 200.5 | 213.9 | 190.8 | -4.84% | yes |
| `56382178-95dc-498f-889f-bbd9abe8a8e4` | Los Angeles | Medium | 187 | 243.6 | 267.1 | 231.5 | -4.96% | yes |

Nearest neighbour is longer than the driver on all ten.

## Method

- **Data:** 2021 Amazon Last Mile Routing Research Challenge, training set: 6,112 routes from 17 stations.
- **Sample:** 50 routes from each of the 5 cities, drawn with seed 2021 before any travel time was read: 10 for dev,
  40 for final. Nothing was filtered out, including the routes that Amazon scored "Low". Cities count equally here,
  although the full set has far more routes from Los Angeles, so the overall figures are not an average for the full set.
- **Same rules for all three:** start at the station, visit every stop once, return to the station. Times come from the
  dataset's own matrix for that route. The program checks each order for missing or repeated stops.
- **The drive back** is an assumption: the dataset gives the driver's order up to the last stop. The third row
  above leaves the drive back out for both; RouteCore still planned with it.
- **No hints:** the solver gets the stops sorted by name, never the driver's order.
- **Travel time only:** the matrix holds estimated driving times, not what was measured on the day. Time at the door is
  left out; it does not depend on the order in this data.
- **Intervals:** Wilson for rates, order statistics for medians. Equal means within a millionth of a second.
- **Solve time:** one thread, Java 21, Intel Xeon at 2.3 GHz, without reading files. It varies by machine.

## What changed, using dev only

| Version | Dev routes equal or lower | Median difference | Median solve time |
|---|---:|---:|---:|
| Before this work | 47 of 50 | -8.2% | 2.4 ms |
| 2-opt fixed for direction | 35 of 50 | -2.9% | 0.9 ms |
| + Or-opt (move 1 to 3 stops) | 49 of 50 | -8.1% | 2.6 ms |
| + 300 restarts from small changes (**final**) | 50 of 50 | -11.0% | 216 ms |

The old 2-opt assumed that A to B takes as long as B to A. On these matrices that is false, so it accepted moves that made
routes longer, and on one dev route it ended up worse than its own nearest-neighbour start. The rate dropped when this was fixed,
because those wrong moves also shook the search out of dead ends by accident. The restarts now do that on purpose and
keep a new route only if it is no longer than the old one. The old version already scored 94% on dev; it was not run on final.

100 and 1,000 restarts, and shorter restarts, were also tried on dev. All met the target on 50 of 50; 1,000 saved another 0.4% of total
time for about 3.6 times the solve time.

## Next fixes

1. **Time windows and time at the door.** Read them from the package data, count late deliveries for both orders, and
   make the solver respect them. Until then the comparison favours RouteCore.
2. **Areas and parking.** Drivers tend to finish one zone before the next. Add a cost for leaving a zone early and for
   each new parking spot, then compare again.
3. **Faster restarts.** Each restart searches the whole route again. Searching only near the change should allow many more
   restarts in the same time.

## Run it again

Needs Python 3.8+, JDK 17+ and Maven. The script reads about 1.9 GB and keeps 41 MB in `data/amazon/`, which git ignores.

```bash
python3 scripts/amazon_routes.py
mvn -q compile
java -cp target/classes routecore.Main bench real data/amazon/final
```

Use `data/amazon/dev` for the dev routes. The script prints a checksum of the chosen route ids:
`d3213ec94e329cb4` for dev and `4f10359ad4b3cbe0` for final. Everything except solve time should come out the same.

## Data credit and licence

Amazon Last Mile Routing Research Challenge data, © Amazon.com, Inc. or its affiliates, from
[the Registry of Open Data on AWS](https://registry.opendata.aws/amazon-last-mile-challenges/), under
[CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). **Non-commercial use only.** The data was sampled and
converted for this test and is not in this repository. RouteCore's MIT licence does not cover it.
