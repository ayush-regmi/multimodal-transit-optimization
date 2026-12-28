"""Draw the charts in plot/ from csv/results.csv. Every marker and number is computed from the data."""
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd
from matplotlib.colors import BoundaryNorm, ListedColormap
from matplotlib.ticker import FuncFormatter

from optimized import BUS_HOUR, MAX_AVG_MINUTES, METRO_TRAIN_HOUR, RESULTS_FILE, cheapest, summarize

PLOT_DIR = Path("plot")

INK, MUTED, GRID, AXIS = "#191919", "#666666", "#e7e7e7", "#c2c2c2"
BLUE, ORANGE = "#257de0", "#f47230"
COLORS = {0.22: BLUE, 1.0: ORANGE}
NAMES = {0.22: "22% of commuters ride", 1.0: "All commuters ride"}

# Trip time classes for the heatmap, light (fast) to dark (slow)
CLASS_EDGES = [0, MAX_AVG_MINUTES, 50, 60, 90, 150, 10_000]
CLASS_NAMES = [f"{MAX_AVG_MINUTES} or less (meets target)", "45–50", "50–60", "60–90", "90–150", "Over 150"]
CLASS_COLORS = ["#cce3fd", "#9dc8f7", "#6aabf1", "#257de0", "#1757ac", "#0e3d7e"]

plt.rcParams.update({
    "font.family": "sans-serif",
    "font.sans-serif": ["Helvetica Neue", "Arial", "Liberation Sans", "DejaVu Sans"],
    "font.size": 11,
    "text.color": INK,
    "axes.edgecolor": AXIS,
    "axes.labelcolor": MUTED,
    "axes.spines.top": False,
    "axes.spines.right": False,
    "xtick.color": MUTED,
    "ytick.color": MUTED,
    "grid.color": GRID,
    "grid.linewidth": 0.8,
    "axes.axisbelow": True,
})


def headline(fig, title, subtitle):
    fig.text(0.02, 0.965, title, fontsize=15, fontweight="bold", va="top")
    fig.text(0.02, 0.905, subtitle, fontsize=11, color=MUTED, va="top")


def save(fig, name):
    PLOT_DIR.mkdir(exist_ok=True)
    fig.savefig(PLOT_DIR / name, dpi=160, facecolor="white")
    plt.close(fig)
    print(f"Saved {PLOT_DIR / name}")


def dot(ax, x, y, color):
    ax.plot(x, y, "o", ms=10, color=color, mec="white", mew=2, zorder=5, clip_on=False)


def fleet_name(fleet):
    return f"{int(fleet['Trains'])} trains, {int(fleet['Buses'])} buses"


def target_line(ax):
    ax.axhline(MAX_AVG_MINUTES, color=MUTED, lw=1.5, dashes=(6, 4), zorder=2)


def plot_heatmap(fleets, chosen):
    """Which fleets meet the target?"""
    fig, axes = plt.subplots(1, 2, figsize=(11, 6), sharey=True)
    fig.subplots_adjust(left=0.07, right=0.98, top=0.79, bottom=0.2, wspace=0.07)
    cmap, norm = ListedColormap(CLASS_COLORS), BoundaryNorm(CLASS_EDGES, len(CLASS_COLORS))

    for ax, (share, group) in zip(axes, fleets.groupby("TransitShare")):
        grid = group.pivot(index="Trains", columns="Buses", values="AvgMinutes")
        # Same test as the selection: the whole confidence interval must be within the target
        upper = group.assign(Upper=group["AvgMinutes"] + group["MarginMinutes"])
        meets = upper.pivot(index="Trains", columns="Buses", values="Upper") <= MAX_AVG_MINUTES
        shown = grid.mask(~meets & (grid <= MAX_AVG_MINUTES), MAX_AVG_MINUTES + 0.01)
        ax.pcolormesh(shown.columns, shown.index, shown.values, cmap=cmap, norm=norm, shading="nearest", rasterized=True)
        best = chosen[share]
        dot(ax, best["Buses"], best["Trains"], ORANGE)
        ax.annotate("Cheapest:\n" + fleet_name(best).replace(", ", ",\n"), (best["Buses"], best["Trains"]),
                    xytext=(10, 12), textcoords="offset points", fontsize=10.5, linespacing=1.3)
        ax.set_title(NAMES[share], loc="left", fontsize=12, color=INK)
        ax.set_xlabel("Buses")
    axes[0].set_ylabel("Trains")

    handles = [plt.Rectangle((0, 0), 1, 1, color=c) for c in CLASS_COLORS]
    fig.legend(handles, CLASS_NAMES, title="Average trip, minutes", loc="lower center", ncol=6, frameon=False,
               fontsize=10, title_fontsize=10, handlelength=1.2, columnspacing=1.6)
    headline(fig, "Too few trains or too few buses both make trips slow",
             "Average trip time for every fleet tested. The dot marks the cheapest fleet that meets the target.")
    save(fig, "1_fleet_heatmap.png")


def plot_tradeoff(fleets, chosen):
    """What does a faster trip cost?"""
    fig, ax = plt.subplots(figsize=(10, 6))
    fig.subplots_adjust(left=0.08, right=0.96, top=0.82, bottom=0.12)

    for share, group in fleets.groupby("TransitShare"):
        cost = group["Trains"] * METRO_TRAIN_HOUR + group["Buses"] * BUS_HOUR
        ordered = group.assign(Cost=cost / 1000).sort_values(["Cost", "AvgMinutes"])
        # Keep fleets that are faster than every cheaper one
        frontier = ordered[ordered["AvgMinutes"] < ordered["AvgMinutes"].cummin().shift(fill_value=float("inf"))]
        ax.plot(frontier["Cost"], frontier["AvgMinutes"], color=COLORS[share], lw=2, label=NAMES[share])

        slower = cheapest(group, max_minutes=50)
        for fleet, offset in ((slower, (10, 6)), (chosen[share], (4, -36))):
            x = fleet["CostPerHour"] / 1000
            dot(ax, x, fleet["AvgMinutes"], COLORS[share])
            ax.annotate(f"{fleet_name(fleet)}: ${x:,.0f}K", (x, fleet["AvgMinutes"]), xytext=offset,
                        textcoords="offset points", fontsize=10.5)

    target_line(ax)
    ax.text(399, MAX_AVG_MINUTES + 0.8, f"Target: {MAX_AVG_MINUTES} minutes", ha="right", fontsize=10.5, color=MUTED)
    ax.set(xlim=(0, 400), ylim=(35, 100), xlabel="Operating cost of the whole fleet per hour", ylabel="Average trip, minutes")
    ax.xaxis.set_major_formatter(FuncFormatter(lambda v, _: f"${v:,.0f}K" if v else "$0"))
    ax.grid(axis="y")
    ax.legend(frameon=False, loc="upper right")

    low = fleets[fleets["TransitShare"] == 0.22]
    saving = 1 - cheapest(low, max_minutes=50)["CostPerHour"] / chosen[0.22]["CostPerHour"]
    headline(fig, "The last few minutes are the expensive ones",
             f"Fastest average trip at each cost. With 22% of commuters riding, a 50-minute target costs {saving:.0%} less than 45.")
    save(fig, "2_cost_vs_trip_time.png")


def plot_trains(fleets, chosen):
    """When do extra trains stop helping?"""
    fig, ax = plt.subplots(figsize=(10, 6))
    fig.subplots_adjust(left=0.08, right=0.96, top=0.82, bottom=0.12)
    widest = 0

    for share, group in fleets.groupby("TransitShare"):
        best = chosen[share]
        line = group[group["Buses"] == best["Buses"]].sort_values("Trains")
        mean, margin = line["AvgMinutes"], line["MarginMinutes"]
        widest = max(widest, margin[mean <= 120].max())
        ax.fill_between(line["Trains"], mean - margin, mean + margin, color=COLORS[share], alpha=0.25, lw=0)
        ax.plot(line["Trains"], mean, color=COLORS[share], lw=2, label=f"{NAMES[share]}, {int(best['Buses'])} buses")
        dot(ax, best["Trains"], best["AvgMinutes"], COLORS[share])
        ax.annotate(f"{int(best['Trains'])} trains", (best["Trains"], best["AvgMinutes"]), xytext=(0, 12),
                    textcoords="offset points", fontsize=10.5)

    target_line(ax)
    ax.text(80, MAX_AVG_MINUTES + 2, f"Target: {MAX_AVG_MINUTES} minutes", ha="right", fontsize=10.5, color=MUTED)
    ax.set(xlim=(0, 80), ylim=(0, 120), xlabel="Trains", ylabel="Average trip, minutes")
    ax.grid(axis="y")
    ax.legend(frameon=False, loc="upper right")
    headline(fig, "Extra trains help a lot, then hardly at all",
             "Average trip time as trains are added, with the number of buses fixed at the chosen fleet's.\n"
             f"Shaded 95% confidence bands are at most ±{widest:.1f} minutes, so they are barely visible.")
    save(fig, "3_trip_time_vs_trains.png")


def main():
    fleets = summarize(pd.read_csv(RESULTS_FILE))
    chosen = {share: cheapest(group) for share, group in fleets.groupby("TransitShare")}
    plot_heatmap(fleets, chosen)
    plot_tradeoff(fleets, chosen)
    plot_trains(fleets, chosen)


if __name__ == "__main__":
    main()
