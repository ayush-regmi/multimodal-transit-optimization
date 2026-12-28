"""Tests for the fleet selection. Run with: python -m unittest"""
import statistics
import unittest

import pandas as pd

from optimized import cheapest, summarize


def runs(trains, buses, minutes, served=1.0):
    """One row per run of a fleet, as in results.csv."""
    return [{"TransitShare": 1.0, "Trains": trains, "Buses": buses, "Seed": seed, "AvgServiceTime": value,
             "LongestServiceTime": 90, "CompletedJobs": int(1000 * served), "GeneratedJobs": 1000}
            for seed, value in enumerate(minutes)]


def fleets(*groups):
    return summarize(pd.DataFrame([row for group in groups for row in group]))


def size(fleet):
    return int(fleet["Trains"]), int(fleet["Buses"])


class CheapestTest(unittest.TestCase):
    good = runs(10, 100, [44] * 5)

    def test_picks_the_cheaper_of_two_good_fleets(self):
        self.assertEqual(size(cheapest(fleets(self.good, runs(10, 90, [44.5] * 5)))), (10, 90))

    def test_rejects_a_slow_fleet(self):
        self.assertEqual(size(cheapest(fleets(self.good, runs(9, 100, [46] * 5)))), (10, 100))

    def test_rejects_a_fleet_that_leaves_passengers_behind(self):
        self.assertEqual(size(cheapest(fleets(self.good, runs(8, 100, [40] * 5, served=0.9)))), (10, 100))

    def test_rejects_a_fleet_whose_confidence_interval_crosses_the_target(self):
        uncertain = runs(9, 100, [44.9, 45.0, 44.7, 45.2, 44.9])  # mean 44.94
        self.assertEqual(size(cheapest(fleets(self.good, uncertain))), (10, 100))

    def test_train_cost_changes_the_choice(self):
        both = fleets(self.good, runs(12, 85, [44] * 5))
        self.assertEqual(size(cheapest(both)), (10, 100))
        self.assertEqual(size(cheapest(both, train_hour=1)), (12, 85))

    def test_no_fleet_meets_the_target(self):
        self.assertIsNone(cheapest(fleets(self.good), max_minutes=30))


class SummarizeTest(unittest.TestCase):
    def test_margin_is_a_95_percent_t_interval(self):
        minutes = [44.9, 45.0, 44.7, 45.2, 44.9]
        margin = fleets(runs(1, 1, minutes))["MarginMinutes"].iloc[0]
        self.assertAlmostEqual(margin, 2.776 * statistics.stdev(minutes) / 5**0.5)

    def test_rejects_duplicate_runs(self):
        with self.assertRaises(ValueError):
            fleets(runs(1, 1, [1] * 5), runs(1, 1, [1] * 5))

    def test_rejects_missing_runs(self):
        with self.assertRaises(ValueError):
            fleets(runs(1, 1, [1] * 5), runs(2, 1, [1] * 3))


if __name__ == "__main__":
    unittest.main()
