# Data sources and assumptions

This project models a hypothetical rail corridor. It uses public data for where people live, work and
when they travel. It is not a model of actual WMATA or MARC service.

## Station data (`csv/stations.csv`)

Census figures are from the American Community Survey (ACS) 2020–2024 5-year estimates, read through
[Census Reporter](https://censusreporter.org) in December 2026.

| Column | Source |
|---|---|
| `population` | Table B01003, total population |
| `outboundCommuters` | Table B08008, workers who live in the place and work outside it |
| `inboundWorkers` | Table B08604 (workers by workplace) minus workers in B08008 who both live and work in the place |
| `originDistance` | Kilometres from Frederick, adding the straight-line distance between consecutive stops |

Places used, with Census place codes: Frederick city (2430325), Urbana CDP (2479900), Germantown CDP
(2432025), Gaithersburg city (2431175), Rockville city (2467675), Silver Spring CDP (2472450), College
Park city (2418750) and Washington, DC (1150000).

Coordinates come from the Wikipedia articles for the Frederick, Germantown, Gaithersburg, Rockville,
Silver Spring, College Park–University of Maryland and Washington Union stations, and for the town of
Urbana, which has no station. Real track is longer than a straight line, so travel times lean optimistic.

ACS figures are survey estimates with margins of error, for example 20,962 ± 1,125 outbound commuters
for Frederick.

## Demand (`src/CommuteDemand.java`)

- **Trips to work** start at home. Departure times follow table B08302, summed over the eight places.
- **Destinations** are split in proportion to `inboundWorkers` at the other stations.
- **Trips home** reverse each trip to work, 9 hours after the commuter left home.

Assumptions not taken from data:

- **Everyone who leaves their town for work travels to another station on this line, by this system.**
  This makes demand an upper limit of 403,662 trips a day. For comparison, about 22% of commuters living in
  these places use public transportation (table B08301, excluding people who work from home).
  The experiment therefore reports two cases: 22% and 100% of commuters.
- Distance does not make a destination less likely.
- The 9-hour gap between leaving for work and heading home is the same for everyone.
- Only commuting is modelled: no school, shopping or leisure trips, and only a typical workday.

## Trains and buses (`src/Main.java`)

| Parameter | Value | Basis |
|---|---|---|
| Train speed between stops | 80 km/h (50 mph) | Assumption, chosen between the two figures below. Stop time is added separately |
| Train capacity | 1,000 passengers | Assumption |
| Minimum headway | 90 seconds | Assumption |
| Bus speed between stops | 20 km/h | Assumption. Metrobus averages 9.3 mph (15 km/h) across the whole system, and this corridor is mostly suburban. Stop time is added separately |
| Bus capacity | 50 passengers | Assumption |

Reference speeds: the [MARC Brunswick Line](https://en.wikipedia.org/wiki/Brunswick_Line), which serves
part of this corridor, averages 34 mph (55 km/h) including stops. [Washington Metro](https://en.wikipedia.org/wiki/Washington_Metro)
trains have a top speed of 75 mph (120 km/h). Metrobus speed is from
[The 51st, July 2026](https://51st.news/metro-tried-to-make-bus-service-better-somehow-ridership-and-speeds-are-both-down/),
which cites federal data.

## Operating costs (`optimized.py`)

Costs per vehicle revenue hour are the 2025 figures in the National Transit Database table
[2022 - 2025 NTD Annual Data - Metrics](https://data.transportation.gov/d/ekg5-frzt).

| Service | Cost per vehicle-hour | Used for |
|---|---|---|
| Metrobus (WMATA, bus) | $271.83 | Buses |
| Metrorail (WMATA, heavy rail) | $438.12 per car | Trains, main case |
| MARC (Maryland MTA, commuter rail) | $1,184.43 per car | Trains, high-cost check |

A 1,000-passenger train is taken as 8 cars. `CostPerHour` is the cost of running the whole fleet for one
hour. It covers operations only, not buying vehicles or building the line.
