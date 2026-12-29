// Runs the simulation off the main thread so the sliders stay smooth.
import data from "./data.js";
import { simulate } from "./sim.js";

self.onmessage = ({ data: fleet }) => {
  const result = simulate({ stations: data.stations, ...fleet });
  self.postMessage({ fleet, result });
};
