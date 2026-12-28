"""Pick the cheapest fleet that meets a fixed service target.

Reads csv/results.csv (written by the Java experiment, one row per simulation run) and writes
csv/optimal_configuration.csv and csv/sensitivity.csv.
"""
import pandas as pd

RESULTS_FILE = "csv/results.csv"

# Service target. Fixed numbers, so the answer does not depend on which fleets were tested.
MIN_SERVED = 0.95        # completed trips / generated trips, in every run
MAX_AVG_MINUTES = 45     # average trip including bus ride and waiting

# Operating cost per vehicle-hour in 2025, from the National Transit Database (docs/data-sources.md).
# Rail costs are per car, and a 1,000-passenger train is taken as 8 cars.
CARS_PER_TRAIN = 8
BUS_HOUR = 271.83                       # Metrobus
METRO_TRAIN_HOUR = CARS_PER_TRAIN * 438.12     # Metrorail
MARC_TRAIN_HOUR = CARS_PER_TRAIN * 1184.43     # MARC commuter rail, used as a high-cost check

# Two-sided 95% t values by number of runs
T_95 = {3: 4.303, 5: 2.776, 10: 2.262}

FLEET = ["TransitShare", "Trains", "Buses"]


def summarize(runs):
    """Combine the runs of each fleet into a mean trip time with a 95% confidence interval."""
    if runs.duplicated(FLEET + ["Seed"]).any():
        raise ValueError("results.csv contains the same run twice")
    runs = runs.assign(Served=runs["CompletedJobs"] / runs["GeneratedJobs"])
    fleets = runs.groupby(FLEET, as_index=False).agg(
        Runs=("Seed", "size"),
        AvgMinutes=("AvgServiceTime", "mean"),
        StdDev=("AvgServiceTime", "std"),
        LongestMinutes=("LongestServiceTime", "max"),
        Served=("Served", "min"),
    )
    if fleets["Runs"].nunique() != 1:
        raise ValueError("Some fleets have fewer runs than others")
    n = int(fleets["Runs"].iloc[0])
    fleets["MarginMinutes"] = T_95[n] * fleets["StdDev"] / n**0.5
    return fleets


def cheapest(fleets, max_minutes=MAX_AVG_MINUTES, train_hour=METRO_TRAIN_HOUR):
    """Cheapest fleet that meets the target, or None. The whole confidence interval must pass."""
    meets = fleets[(fleets["Served"] >= MIN_SERVED)
                   & (fleets["AvgMinutes"] + fleets["MarginMinutes"] <= max_minutes)]
    if meets.empty:
        return None
    cost = meets["Trains"] * train_hour + meets["Buses"] * BUS_HOUR
    return meets.assign(CostPerHour=cost).sort_values(["CostPerHour", "Trains"]).iloc[0]


def describe(share, best):
    return {
        "TransitShare": share,
        "Trains": int(best["Trains"]),
        "Buses": int(best["Buses"]),
        "AvgMinutes": round(best["AvgMinutes"], 1),
        "MarginMinutes": round(best["MarginMinutes"], 2),
        "LongestMinutes": round(best["LongestMinutes"]),
        "ServedPercent": round(100 * best["Served"], 1),
        "CostPerHour": round(best["CostPerHour"]),
    }


def main():
    fleets = summarize(pd.read_csv(RESULTS_FILE))
    chosen, sensitivity = [], []

    for share, group in fleets.groupby("TransitShare"):
        best = cheapest(group)
        if best is None:
            print(f"No fleet meets the target when {share:.0%} of commuters use transit")
        else:
            chosen.append(describe(share, best))
        for minutes in (44, 45, 50, 60):
            for label, train_hour in (("Metrorail", METRO_TRAIN_HOUR), ("MARC", MARC_TRAIN_HOUR)):
                option = cheapest(group, minutes, train_hour)
                if option is not None:
                    sensitivity.append({"TargetMinutes": minutes, "TrainCost": label, **describe(share, option)})

    chosen, sensitivity = pd.DataFrame(chosen), pd.DataFrame(sensitivity)
    chosen.to_csv("csv/optimal_configuration.csv", index=False)
    sensitivity.to_csv("csv/sensitivity.csv", index=False)

    print(f"Target: {MIN_SERVED:.0%} of trips completed, average trip at most {MAX_AVG_MINUTES} minutes")
    print("\nCheapest fleet that meets it:")
    print(chosen.to_string(index=False))
    print("\nHow the answer changes with the target and the cost of a train:")
    print(sensitivity.to_string(index=False))


if __name__ == "__main__":
    main()
