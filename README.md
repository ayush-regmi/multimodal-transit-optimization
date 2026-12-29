# Multimodal Transit Simulation

**A simulation of how fleet size affects trip times and operating costs on a commuter transit network.**

**[Open the live dashboard](https://multimodal-transit-simulation-web.vercel.app)**

This project simulates a day of commuting on a hypothetical eight-station rail line from Frederick, Maryland
to Washington, DC, with feeder buses at every station. It tests 3,003 fleets and picks the cheapest one that
meets a fixed service target. The simulation is written in Java, the analysis in Python, and an interactive
dashboard runs the same model in the browser.

[![Dashboard with sliders for trains and buses, the simulation results, and trains moving between eight stations at 8:35 AM.](docs/images/dashboard.png)](https://multimodal-transit-simulation-web.vercel.app)

**Contents:** [Result](#result) · [Dashboard](#dashboard) · [How it works](#how-it-works) · [Run it](#run-it) ·
[Deploy](#deploy-the-dashboard) · [Project layout](#project-layout) · [Limitations](#limitations) · [Audit](#what-an-audit-of-the-first-version-found) ·
[Credits](#credits)

## Result

The objective is the lowest hourly operating cost with an average trip of 45 minutes or less, including waiting,
and at least 95% of trips completed.

| Demand | Cheapest fleet | Average trip | Longest trip | Operating cost |
|---|---|---|---|---|
| 22% of commuters ride (about today's transit share) | **21 trains, 90 buses** | 44.9 min | 83 min | $98,000 per hour |
| All commuters ride (upper limit) | **49 trains, 280 buses** | 44.9 min | 98 min | $248,000 per hour |

**The last few minutes are the expensive ones.** With 22% of commuters riding, accepting a 50-minute average
cuts the fleet to 11 trains and 60 buses, and the cost by 44%.

![Line chart of average trip time against hourly operating cost. Trip time falls steeply at first, then levels off just above 42 minutes.](plot/2_cost_vs_trip_time.png)

The full method, more charts and sensitivity checks are in [docs/experiment.md](docs/experiment.md).

## Dashboard

The [live dashboard](https://multimodal-transit-simulation-web.vercel.app) simulates one day for any fleet you
choose, usually in under a second. To run it on your own computer instead, use this command from the project
folder and go to http://localhost:8000:

```bash
python -m http.server 8000 -d web
```

### Choose a fleet and compare it with the targets

Sliders set the number of trains and buses, and ridership can be 22% or 100% of commuters. The results show
each target next to its actual value. **Apply lowest-cost fleet** loads the best fleet from the full experiment.

Here, 8 trains replace the recommended 21. The fleet costs $45,565 less per hour, but the average trip takes
60.3 minutes, which misses the target by 15.3. Network Activity shows why: at 8:35 AM, several trains are full
and 1,217 people are waiting at Silver Spring.

![Results for 8 trains and 90 buses. The travel time target is exceeded, and passengers queue at most stations.](docs/images/undersized-fleet.png)

### See what makes up a trip

The breakdown splits the average trip into waiting and riding. With the recommended 21 trains and 90 buses,
only about 3 of the 44.9 minutes are spent waiting. That leaves little for a larger fleet to save: no fleet
tested averages below about 42 minutes. The queue chart shows the morning and evening peaks.

![Trip time breakdown and a chart of passengers waiting through the day, with peaks near 8:30 AM and 5:30 PM.](docs/images/trip-time-and-queues.png)

### Compare every fleet

The heatmap shows the average trip time for all 3,003 fleets over five simulated days. The black line marks the
45-minute target, and the ring marks the lowest-cost fleet that qualifies. Hovering over a cell shows its
details, and selecting it loads that fleet.

![Heatmap of average trip time by number of trains and buses, with the 45-minute target outlined.](docs/images/fleet-heatmap.png)

The dashboard's JavaScript simulation is tested against the stored results of the Java one.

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
git clone https://github.com/ayush-regmi/multimodal-transit-simulation.git
cd multimodal-transit-simulation
pip install -r requirements.txt
python optimized.py    # pick the fleets
python plots.py        # draw the charts
python export_web.py   # update the dashboard's data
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
node --test web/sim.test.js    # needs Node.js 22 or newer
```

GitHub Actions runs the tests on every push. It can also run the full experiment, started by hand from the
Actions tab.

## Deploy the dashboard

The `web/` folder is a static site with no build step or server code, because the simulation runs in the
visitor's browser. The [live version](https://multimodal-transit-simulation-web.vercel.app) is hosted on
[Vercel](https://vercel.com). To host your own copy there, import the repository and use these settings:

| Setting | Value |
|---|---|
| Root Directory | `web` |
| Framework Preset | Other |
| Build and output settings | Leave as they are |

Vercel then redeploys the site whenever `master` changes. Any other static host can serve the same folder.

## Project layout

| Path | Contents |
|---|---|
| `src/` | Simulation and its tests. `Main.java` sets up the experiment and `Simulation.java` runs one day |
| `optimized.py` | Picks the cheapest fleet that meets the target |
| `plots.py` | Draws the charts in `plot/` |
| `web/` | Dashboard. `export_web.py` writes its data file |
| `csv/` | Station data, simulation results and chosen fleets |
| `docs/` | [Experiment](docs/experiment.md), and [data sources and assumptions](docs/data-sources.md). `docs/images/` holds the screenshots |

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

This project began as a capstone for CMIS202 at our community college, built by a team of four. The model and
experiment were later corrected and extended into the version described here.
