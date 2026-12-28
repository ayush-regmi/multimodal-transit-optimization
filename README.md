# Multimodal Transit Optimization

**What is the cheapest mix of trains and buses that still gives commuters a good trip?**

This project simulates a day of commuting on a hypothetical eight-station rail line from Frederick, Maryland
to Washington, DC, with feeder buses at every station. It tests 3,003 fleets and picks the cheapest one that
meets a fixed service target. The simulation is written in Java and the analysis in Python.

## Result

The target is an average trip of 45 minutes or less, including waiting, with at least 95% of trips completed.

| Demand | Cheapest fleet | Average trip | Longest trip | Operating cost |
|---|---|---|---|---|
| 22% of commuters ride (about today's transit share) | **21 trains, 90 buses** | 44.9 min | 83 min | $98,000 per hour |
| All commuters ride (upper limit) | **49 trains, 280 buses** | 44.9 min | 98 min | $248,000 per hour |

**The last few minutes are the expensive ones.** With 22% of commuters riding, accepting a 50-minute average
cuts the fleet to 11 trains and 60 buses, and the cost by 44%.

![Line chart of average trip time against hourly operating cost. Trip time falls steeply at first, then levels off just above 42 minutes.](plot/2_cost_vs_trip_time.png)

The full method, more charts and sensitivity checks are in [docs/experiment.md](docs/experiment.md).

## How it works

1. **Passengers** appear at bus stops through the day. Census data sets how many commuters each town has,
   where they work and when they leave home. Everyone travels home 9 hours after leaving.
2. **Buses** leave at even intervals and take passengers to their train station.
3. **Trains** run back and forth along the line. An event queue processes each arrival in time order. Trains
   have limited seats, stop for longer when more people get on or off, and stay at least 90 seconds apart.
4. **The experiment** runs every fleet with the same five sets of passengers, in two demand cases. That makes
   30,030 simulations, run in parallel.
5. **The analysis** keeps fleets whose 95% confidence interval meets the target, then picks the cheapest using
   operating costs from the National Transit Database.

## Run it

You need Python 3.11 or newer. The simulation results are included, so the analysis takes a few seconds:

```bash
git clone https://github.com/ayush-regmi/multimodal-transit-optimization.git
cd multimodal-transit-optimization
pip install -r requirements.txt
python optimized.py    # pick the fleets
python plots.py        # draw the charts
```

To rerun all the simulations, you also need Java 17 or newer. This takes about 6 minutes on an 11-core laptop:

```bash
javac -d out src/*.java
java -cp out Main
```

To run the tests:

```bash
java -ea -cp out UnitTest
python -m unittest
```

GitHub Actions runs the tests on every push. It can also run the full experiment, started by hand from the
Actions tab.

## Project layout

| Path | Contents |
|---|---|
| `src/` | Simulation and its tests. `Main.java` sets up the experiment and `Simulation.java` runs one day |
| `optimized.py` | Picks the cheapest fleet that meets the target |
| `plots.py` | Draws the charts in `plot/` |
| `csv/` | Station data, simulation results and chosen fleets |
| `docs/` | [Experiment](docs/experiment.md), and [data sources and assumptions](docs/data-sources.md) |

## Limitations

This is a model of a hypothetical line, not of real WMATA or MARC service, and not advice for a transit agency.

- **Speeds are assumptions, and they matter most.** Trains run at 80 km/h between stops. At 55 km/h, the
  21-train fleet would average 60 minutes instead of 45.
- **Trips end at the destination station.** Getting from there to work or home is not counted.
- **Demand is simplified.** It covers commuting on a typical workday, and distance does not make a destination
  less likely.
- **Costs cover operations only,** not buying vehicles or building the line.

## What an audit of the first version found

The first version recommended 55 trains and 280 buses, with a "79.1% service level". Checking that result
showed it came from the model's own bugs and rules:

| Problem | Effect | Fix |
|---|---|---|
| The service level compared trips with total workers, not with trips requested | 79% was simply the demand setting. Almost every simulated passenger finished their trip | Measure completed trips as a share of requested trips |
| A rule required at least 5 buses per train | The rule set the 280 buses. Without it, the same data gave 70 | Remove the rule and choose by cost |
| All trains waited for the slowest one at each step | Trains bunched up, with as many as 14 at one station at once | Give each train its own schedule in an event queue |
| Trips started where the jobs are, with no trips home | Most morning trips started in DC | Use Census data on where commuters live and work |
| Trains ran at 250 km/h | Trips looked far too fast | Use 80 km/h, between MARC's average and Metro's top speed |

The tests now cover the simulation bugs.

## Credits

Caleb Orchard and Ayush Regmi built the original simulation as a CMIS202 capstone project in spring 2025.
Caleb wrote much of the original engine, including the queues, the train and station logic, and the first unit
tests. Ayush added the station configuration and output, and later the parallel experiment, the analysis and
the automation, followed by the corrected model and new experiment described here.
