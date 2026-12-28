# Fleet experiment

**Question:** what is the cheapest mix of trains and buses that gives commuters a good service?

**Service target:** at least 95% of trips completed, and an average trip of at most 45 minutes. A trip
runs from arriving at a bus stop to getting off the train, including all waiting.

## Method

- Every fleet of 4–80 trains and 20–400 buses (in steps of 10) is simulated: 3,003 fleets.
- There are two demand cases. In the first, 22% of commuters use the system, about today's share using
  public transportation. In the second, all of them do, which is an upper limit.
- Each fleet runs with 5 random seeds, giving 30,030 simulations. All fleets face the same 5 sets of passengers.
- A fleet passes only if its whole 95% confidence interval for the average trip is within the target.
- Among the fleets that pass, the one with the lowest hourly operating cost is chosen.

## Results

| Demand | Trains | Buses | Average trip | Longest trip | Operating cost per hour |
|---|---|---|---|---|---|
| 22% of commuters | 21 | 90 | 44.9 min | 83 min | $98,000 |
| 100% of commuters | 49 | 280 | 44.9 min | 98 min | $248,000 |

![Average trip time for every fleet](../plot/1_fleet_heatmap.png)

**The last few minutes are expensive.** In the 22% case, accepting a 50-minute average instead of 45 needs
only 11 trains and 60 buses, and costs 44% less ($55,000 an hour). No fleet tested averages below about
42 minutes, because the bus ride and train travel take most of that time.

![Fastest average trip at each cost](../plot/2_cost_vs_trip_time.png)

**Extra trains stop helping.** With buses fixed at the chosen number, trips get much faster at first, then level off.

![Average trip time as trains are added](../plot/3_trip_time_vs_trains.png)

**The choice barely depends on what a train costs.** Using MARC's much higher rail cost changes the 22% fleet
from 21 trains and 90 buses to 20 trains and 120 buses, and leaves the 100% fleet unchanged.
`csv/sensitivity.csv` has the full table.

## How far to trust this

- **Random variation is small.** On 30 new seeds, the two chosen fleets averaged 44.9 minutes, ranging
  from 44.8 to 45.1. They sit right at the target, so a few single runs land just over it.
- **Speeds matter much more.** For the 21-train, 90-bus fleet:

  | Change | Average trip |
  |---|---|
  | Base case | 44.9 min |
  | Trains at 55 km/h instead of 80 | 59.7 min |
  | Trains at 110 km/h | 36.0 min |
  | Buses at 15 km/h instead of 20 | 48.5 min |
  | Buses at 30 km/h | 41.6 min |

- The fleet sizes answer this model's question. They are not advice for a real transit agency.
  [Data sources and assumptions](data-sources.md) lists what is simplified.

## Reproduce it

The stored results can be analysed directly, in a few seconds:

```bash
python optimized.py
python plots.py
```

Rerunning the full experiment needs Java 17 or newer and takes about 6 minutes on an 11-core laptop:

```bash
javac -d out src/*.java
java -cp out Main
```
