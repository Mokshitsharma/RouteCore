# RouteCore: research notes

Detailed results, scope and next steps. The overview is in the [README](../README.md).

## Fleet planner, 30 December 2026

- `bench fleet`: 10 days, seeds 1 to 10, 60 random deliveries each on real roads, two-hour windows for about two thirds
  of them. Every day was shorter than nearest-first, by 25.6% to 38.1%, with the same number of vehicles or one fewer.
  The deliveries are generated; real orders cluster more, which changes the gain.
- `bench solomon`: best-known values are the published ones that minimise vehicles first, then distance. R101 is 1.3%
  longer than best known and uses one more vehicle. RC101 is 1.8% shorter and uses two more.
- Every plan in the tests is checked by separate code for load, time windows, return time and double visits.

## Benchmarks that depend on the machine

The k-d tree speed-up at 100,000 points was 408x on the first measurement and 564x, 720x and 765x on 30 December 2026
on a PC with nothing else running. With other benchmarks running at the same time it was 241x. The number of nodes A*
expands does not depend on the machine.

## Limits

- Travel time is distance divided by one speed. There is no live traffic and there are no turn restrictions.
- All vehicles are identical and start from one depot.
- The planner does not try to use fewer vehicles, only fewer kilometres.
