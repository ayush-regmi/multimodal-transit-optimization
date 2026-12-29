// Compares the JavaScript simulation with the stored results of the Java one. Run with: node --test
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import data from "./data.js";
import { distributeBuses, simulate } from "./sim.js";

const rows = readFileSync(new URL("../csv/results.csv", import.meta.url), "utf8").trim().split("\n").slice(1);
// Evenly spread over the file. SAMPLES=300 checks more fleets.
const samples = Number(process.env.SAMPLES ?? 60);

test(`${samples} runs match the Java results`, () => {
  for (let i = 0; i < samples; i++) {
    const row = rows[Math.floor(((i + 0.5) * rows.length) / samples)];
    const [share, trains, buses, seed, average, longest, completed, generated] = row.split(",").map(Number);
    const run = simulate({ stations: data.stations, trains, buses, share, seed });
    assert.equal(run.generated, generated, row);
    assert.equal(run.completed, completed, row);
    assert.ok(Math.abs(run.averageMinutes - average) < 0.00051, `${row}: average ${run.averageMinutes}`);
    assert.ok(Math.abs(run.longestMinutes - longest) < 0.0051, `${row}: longest ${run.longestMinutes}`);
  }
});

test("the four stages add up to the average trip", () => {
  const run = simulate({ stations: data.stations, trains: 21, buses: 90, share: 0.22 });
  assert.ok(Math.abs(run.stageMinutes.reduce((a, b) => a + b) - run.averageMinutes) < 1e-6);
});

test("queues are never negative and end with the passengers left behind", () => {
  const run = simulate({ stations: data.stations, trains: 4, buses: 20, share: 1 });
  let left = 0;
  for (const counts of [...run.waitingAtBusStops, ...run.waitingForTrains]) {
    assert.ok(Math.min(...counts) >= 0);
    left += counts.at(-1);
  }
  const onBoard = run.trainStops.reduce((n, stops) => n + stops.at(-1)[3], 0);
  assert.equal(left + onBoard, run.generated - run.completed);
});

test("every bus is assigned to a station", () => {
  const buses = distributeBuses([500, 300, 1], 20);
  assert.equal(buses.reduce((a, b) => a + b), 20);
  assert.ok(Math.min(...buses) >= 1);
});
