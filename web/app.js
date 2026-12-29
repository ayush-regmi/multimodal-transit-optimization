import data from "./data.js";
import { DURATION } from "./sim.js";

const $ = (id) => document.getElementById(id);
const whole = new Intl.NumberFormat("en-US", { maximumFractionDigits: 0 });
const { stations, target, costPerHour, cases } = data;
const lastStation = stations.length - 1;
const lineLength = stations[lastStation].distance;

const STAGES = ["Bus wait time", "Bus travel time", "Train wait time", "Train travel time"];
const MAP_LIMITS = [43, target.minutes, 50, 60, 90, 150, Infinity];
const MAP_NAMES = MAP_LIMITS.map((limit, i) => !i ? `≤ ${limit}` : limit === Infinity ? `> ${MAP_LIMITS[i - 1]}` : `> ${MAP_LIMITS[i - 1]}–${limit}`);

const fleetCost = ({ trains, buses }) => trains * costPerHour.train + buses * costPerHour.bus;
const css = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

function clockText(minute) {
  const hour = Math.floor(minute / 60) % 24;
  const time = `${hour % 12 || 12}:${String(Math.floor(minute) % 60).padStart(2, "0")} ${hour < 12 ? "AM" : "PM"}`;
  return minute >= 1440 ? `${time} next day` : time;
}

function svgNode(tag, attributes = {}, text) {
  const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
  if (text !== undefined) node.textContent = text;
  return node;
}

function makeTip(parent) {
  const tip = document.createElement("div");
  tip.className = "tip";
  tip.hidden = true;
  parent.append(tip);
  return {
    show(content, x, y) {
      tip.replaceChildren(content);
      tip.hidden = false;
      const left = Math.max(0, Math.min(parent.clientWidth - tip.offsetWidth, x - tip.offsetWidth / 2));
      const above = y - tip.offsetHeight - 12;
      tip.style.transform = `translate(${left}px, ${above < 0 ? y + 12 : above}px)`;
    },
    hide() { tip.hidden = true; },
  };
}

/* Fleet, controls and simulation */

const fleet = { trains: 21, buses: 90, share: 0.22 };
let result = null;

function readAddress() {
  const params = new URLSearchParams(location.hash.slice(1));
  const pick = (name, allowed) => {
    const value = Number(params.get(name));
    if (params.has(name) && allowed.includes(value)) fleet[name] = value;
  };
  pick("trains", data.trains);
  pick("buses", data.buses);
  pick("share", [0.22, 1]);
}

for (const name of ["trains", "buses"]) {
  const input = $(name), values = data[name];
  input.min = values[0];
  input.max = values.at(-1);
  input.step = values[1] - values[0];
  input.addEventListener("input", () => setFleet({ [name]: Number(input.value) }));
}
for (const radio of document.getElementsByName("share")) {
  radio.addEventListener("change", () => setFleet({ share: Number(radio.value) }));
}
const bestFleet = () => cases[fleet.share === 1 ? "1.0" : "0.22"].best;
$("best").addEventListener("click", () => setFleet(bestFleet()));

const worker = new Worker(new URL("./worker.js", import.meta.url), { type: "module" });
let busy = false, waiting = false, slowTimer = 0;

function runSimulation() {
  if (busy) { waiting = true; return; }
  busy = true;
  // Most runs finish first, so the message does not flicker
  slowTimer ||= setTimeout(() => showVerdict("", "Running simulation", "Calculating passenger travel times and operating costs."), 400);
  worker.postMessage({ ...fleet });
}
worker.onmessage = ({ data: message }) => {
  busy = false;
  // The fleet changed during this run, so its result no longer matches the controls
  if (waiting) { waiting = false; runSimulation(); return; }
  clearTimeout(slowTimer);
  slowTimer = 0;
  showResult(message.fleet, message.result);
};
worker.onerror = () => { 
  clearTimeout(slowTimer);
  showVerdict("bad", "Simulation unavailable", "The simulation could not start. A newer browser may be required.");
 };

function setFleet(change) {
  Object.assign(fleet, change);
  showControls();
  drawMap();
  runSimulation();
}

function showControls() {
  for (const name of ["trains", "buses"]) {
    $(name).value = fleet[name];
    $(`${name}-value`).textContent = fleet[name];
  }
  for (const radio of document.getElementsByName("share")) radio.checked = Number(radio.value) === fleet.share;
  history.replaceState(null, "", `#trains=${fleet.trains}&buses=${fleet.buses}&share=${fleet.share}`);
}

function showVerdict(kind, heading, detail) {
  const title = document.createElement("b"), text = document.createElement("p");
  title.className = kind;
  title.textContent = { good: "✓ ", bad: "✕ ", "": "" }[kind] + heading;
  text.textContent = detail;
  $("verdict").replaceChildren(title, text);
  // Fade the previous numbers while a new result is on its way
  $("verdict").parentElement.classList.toggle("pending", !kind);
}

function showGoal(id, met, text) {
  $(id).className = `goal ${met ? "good" : "bad"}`;
  $(id).textContent = `${met ? "✓" : "✕"} ${text}`;
}

function showResult(simulated, newResult) {
  result = newResult;
  const { averageMinutes: average, completed, generated } = result;
  const served = completed / generated;
  const cost = fleetCost(simulated), best = cases[simulated.share === 1 ? "1.0" : "0.22"].best;
  const extra = cost - fleetCost(best);
  const isBest = simulated.trains === best.trains && simulated.buses === best.buses;
  const meets = average <= target.minutes && served >= target.served;

  const servedText = served === 1 ? "100%" : `${(Math.floor(served * 1000) / 10).toFixed(1)}%`;
  const over = average - target.minutes;
  // Uses the rounded average shown on the page, so the two always agree
  const overShown = (average.toFixed(1) - target.minutes).toFixed(1);
  const overText = overShown === "0.0" ? "slightly" : `${overShown} minutes`;

  if (meets && isBest) showVerdict("good", "Service targets met", "Lowest operating cost among qualifying fleet configurations.");
  else if (meets && extra > 0) showVerdict("good", "Service targets met", `Estimated operating cost is $${whole.format(extra)}/hour above the lowest-cost qualifying fleet.`);
  else if (meets) showVerdict("good", "Service targets met", "Met on this simulated day, but the fleet does not qualify across all five simulated days.");
  else if (served >= target.served) showVerdict("bad", "Travel time target exceeded", `Average trip time is ${overText} above the ${target.minutes}-minute target.`);
  else if (over <= 0) showVerdict("bad", "Trip completion below target", `${whole.format(generated - completed)} passenger trips were not completed by the end of the simulation.`);
  else showVerdict("bad", "Service targets unmet", `Average trip time is ${overText} above target, and ${whole.format(generated - completed)} passenger trips were not completed.`);
  showGoal("average-goal", over <= 0, `Target: ≤ ${target.minutes} min`);
  showGoal("served-goal", served >= target.served, `Target: ≥ ${target.served * 100}%`);
  $("cost-goal").textContent = `Lowest qualifying: $${whole.format(fleetCost(best))}`;

  const minutes = (value) => [value, Object.assign(document.createElement("small"), { textContent: " min" })];
  $("average").replaceChildren(...minutes(average.toFixed(1)));
  $("longest").replaceChildren(...minutes(whole.format(result.longestMinutes)));
  $("served").textContent = servedText;
  $("cost").textContent = `$${whole.format(cost)}`;

  drawStages();
  drawWaiting();
  prepareLine();
}

/* Trip time breakdown */

function drawStages() {
  $("stage-bar").replaceChildren(...result.stageMinutes.map((minutes, i) => {
    const part = document.createElement("div");
    part.style.cssText = `flex: ${minutes} 0 0; background: var(--stage-${i})`;
    return part;
  }));
  $("stage-list").replaceChildren(...result.stageMinutes.map((minutes, i) => {
    const item = document.createElement("li"), key = document.createElement("i"), value = document.createElement("b");
    key.style.background = `var(--stage-${i})`;
    value.textContent = `${minutes.toFixed(1)} min`;
    item.append(key, STAGES[i], value);
    return item;
  }));
  const total = document.createElement("li"), value = document.createElement("b");
  total.className = "total";
  value.textContent = `${result.averageMinutes.toFixed(1)} min`;
  total.append("Total average trip time", value);
  $("stage-list").append(total);
}

/* Passenger queues over time */

const waitingTip = makeTip($("waiting-chart"));
let waitingTotals = null, waitingScale = null;

function niceStep(max) {
  const power = 10 ** Math.floor(Math.log10(max / 4));
  return [1, 2, 5, 10].map((n) => n * power).find((step) => step * 4 >= max);
}

function drawWaiting() {
  const total = (lists) => Array.from({ length: DURATION + 1 }, (_, m) => lists.reduce((n, list) => n + list[m], 0));
  waitingTotals = [total(result.waitingAtBusStops), total(result.waitingForTrains)];
  const step = niceStep(Math.max(20, ...waitingTotals[0], ...waitingTotals[1]));
  const top = step * 4;
  const width = $("waiting-chart").clientWidth, height = 256;
  const left = whole.format(top).length * 7 + 30, bottom = height - 46;
  const x = (minute) => left + (minute / DURATION) * (width - left - 4);
  const y = (people) => bottom - (people / top) * (bottom - 8);
  waitingScale = { left, x, width };

  const svg = svgNode("svg", { height, viewBox: `0 0 ${width} ${height}`, role: "img" });
  const peaks = waitingTotals.map((list) => Math.max(...list));
  svg.setAttribute("aria-label", `Line chart. Bus queues peak at ${whole.format(peaks[0])} passengers and train queues at ${whole.format(peaks[1])}.`);
  for (let i = 0; i <= 4; i++) {
    svg.append(svgNode("line", { x1: left, x2: width - 4, y1: y(i * step), y2: y(i * step), stroke: i ? "var(--grid)" : "var(--axis)" }));
    svg.append(svgNode("text", { x: left - 8, y: y(i * step) + 4, "text-anchor": "end" }, whole.format(i * step)));
  }
  for (const [minute, label] of [[0, "12 AM"], [360, "6 AM"], [720, "12 PM"], [1080, "6 PM"], [1440, "12 AM"]]) {
    svg.append(svgNode("text", { x: x(minute), y: bottom + 18, "text-anchor": "middle" }, label));
  }
  svg.append(svgNode("text", { x: (left + width - 4) / 2, y: height - 4, "text-anchor": "middle" }, "Time of day"));
  svg.append(svgNode("text", { x: 10, y: bottom / 2, "text-anchor": "middle", transform: `rotate(-90 10 ${bottom / 2})` }, "Waiting passengers"));
  waitingTotals.forEach((list, i) => {
    // The highest value in each 5 minutes keeps short peaks visible
    let path = "";
    for (let m = 0; m <= DURATION; m += 5) path += `${m ? "L" : "M"}${x(m).toFixed(1)} ${y(Math.max(...list.slice(m, m + 5))).toFixed(1)}`;
    svg.append(svgNode("path", { d: path, fill: "none", stroke: `var(--stage-${i * 2})`, "stroke-width": 2, "stroke-linejoin": "round" }));
  });
  svg.append(svgNode("line", { id: "waiting-cursor", y1: 8, y2: bottom, stroke: "var(--muted)", visibility: "hidden" }));
  $("waiting-chart").querySelector("svg")?.remove();
  $("waiting-chart").prepend(svg);
}

$("waiting-chart").addEventListener("pointermove", (event) => {
  if (!waitingTotals) return;
  const box = $("waiting-chart").getBoundingClientRect(), { left, x, width } = waitingScale;
  const minute = Math.round(((event.clientX - box.left - left) / (width - left - 4)) * DURATION / 5) * 5;
  if (minute < 0 || minute > DURATION) return hideWaiting();
  const at = (list) => whole.format(Math.max(...list.slice(minute, minute + 5)));
  const cursor = $("waiting-cursor");
  cursor.setAttribute("x1", x(minute));
  cursor.setAttribute("x2", x(minute));
  cursor.setAttribute("visibility", "visible");
  waitingTip.show(`${clockText(minute)}: ${at(waitingTotals[0])} in bus queues, ${at(waitingTotals[1])} in train queues`, x(minute), 44);
});
function hideWaiting() {
  waitingTip.hide();
  $("waiting-cursor")?.setAttribute("visibility", "hidden");
}
$("waiting-chart").addEventListener("pointerleave", hideWaiting);

/* Network activity */

const MINUTES_PER_SECOND = 20;
let clock = 7 * 60, playing = !matchMedia("(prefers-reduced-motion: reduce)").matches, lastFrame = 0;
let line = null;

function prepareLine() {
  const width = $("line-chart").clientWidth, narrow = width < 700;
  const barTop = 20, base = 104, track = 126, height = narrow ? 224 : 180;
  const left = narrow ? 44 : 48, right = narrow ? 14 : 48;
  const x = (km) => left + (km / lineLength) * (width - left - right);
  const peak = Math.max(100, ...result.waitingForTrains.map((list) => Math.max(...list)));
  const svg = svgNode("svg", { height, viewBox: `0 0 ${width} ${height}`, role: "img", "aria-label": "Trains moving along the line, with the number of people waiting at each station" });
  svg.append(svgNode("line", { x1: x(0), x2: x(lineLength), y1: track, y2: track, stroke: "var(--axis)", "stroke-width": 4, "stroke-linecap": "round" }));

  const bars = [], counts = [];
  stations.forEach((station) => {
    const at = x(station.distance);
    const bar = svgNode("rect", { x: at - 7, width: 14, rx: 3, fill: "var(--stage-2)" });
    const count = svgNode("text", { x: at, "text-anchor": "middle", class: "strong" });
    svg.append(bar, count);
    svg.append(svgNode("circle", { cx: at, cy: track, r: 6, fill: "var(--surface)", stroke: "var(--ink)", "stroke-width": 2 }));
    const label = narrow
      ? { x: at + 4, y: 160, "text-anchor": "end", transform: `rotate(-45 ${at + 4} 160)` }
      : { x: at, y: 172, "text-anchor": "middle" };
    svg.append(svgNode("text", label, station.name));
    bars.push(bar);
    counts.push(count);
  });

  const trainWidth = narrow ? 9 : 16;
  const trains = result.trainStops.map((stops) => {
    const group = svgNode("g");
    const load = svgNode("rect", { height: 9, rx: 2, fill: "var(--accent)" });
    group.append(svgNode("rect", { width: trainWidth, height: 9, rx: 2, fill: "var(--track)", stroke: "var(--accent)" }), load);
    svg.append(group);
    return { stops, group, load };
  });
  $("line-chart").replaceChildren(svg);
  line = { x, bars, counts, trains, trainWidth, peak, barTop, base, track, narrow };
  drawLine();
}

/** Index of the last stop that starts at or before the given time, or -1. */
function lastStopBefore(stops, time) {
  let low = 0, high = stops.length;
  while (low < high) {
    const middle = (low + high) >> 1;
    if (stops[middle][0] <= time) low = middle + 1;
    else high = middle;
  }
  return low - 1;
}

function drawLine() {
  $("clock").textContent = clockText(clock);
  $("time").value = clock;
  $("time").setAttribute("aria-valuetext", clockText(clock));
  if (!line) return;
  const { x, bars, counts, trains, trainWidth, peak, barTop, base, track, narrow } = line;
  const minute = Math.min(DURATION, Math.floor(clock));

  result.waitingForTrains.forEach((list, i) => {
    const people = list[minute];
    const height = people ? Math.max(2, (people / peak) * (base - barTop)) : 0;
    bars[i].setAttribute("y", base - height);
    bars[i].setAttribute("height", height);
    counts[i].setAttribute("y", base - height - 6);
    // On a phone the stations are too close together to number them all
    counts[i].textContent = people && (!narrow || people > peak * 0.25) ? whole.format(people) : "";
  });

  for (const { stops, group, load } of trains) {
    const index = lastStopBefore(stops, clock);
    const stop = stops[index], next = stops[index + 1];
    if (!stop || (!next && clock > stop[1])) { group.setAttribute("visibility", "hidden"); continue; }
    const here = stations[stop[2]].distance;
    const there = next ? stations[next[2]].distance : here;
    const progress = next ? Math.max(0, Math.min(1, (clock - stop[1]) / (next[0] - stop[1]))) : 0;
    const outbound = next ? there > here : stop[2] === 0;
    group.setAttribute("visibility", "visible");
    group.setAttribute("transform", `translate(${(x(here + (there - here) * progress) - trainWidth / 2).toFixed(1)} ${outbound ? track - 18 : track + 9})`);
    load.setAttribute("width", (trainWidth * stop[3]) / 1000);
  }
}

function frame(now) {
  if (!playing) return;
  const seconds = Math.min(0.1, (now - lastFrame) / 1000);
  lastFrame = now;
  clock += seconds * MINUTES_PER_SECOND;
  if (clock > DURATION) clock = 4 * 60;
  drawLine();
  requestAnimationFrame(frame);
}
function setPlaying(value) {
  playing = value;
  $("play").textContent = playing ? "Pause" : "Resume";
  if (playing) { lastFrame = performance.now(); requestAnimationFrame(frame); }
}
$("play").addEventListener("click", () => setPlaying(!playing));
$("time").addEventListener("input", () => { setPlaying(false); clock = Number($("time").value); drawLine(); });

/* Average trip time by fleet size */

const mapTip = makeTip($("fleet-map"));
let mapScale = null;
const mapClass = (minutes) => MAP_LIMITS.findIndex((limit) => minutes <= limit);

function drawMap() {
  const box = $("fleet-map"), width = box.clientWidth, height = 360;
  const left = 48, right = 6, top = 6, bottom = 44;
  const plotWidth = width - left - right, plotHeight = height - top - bottom;
  const { trains, buses } = data, { averageMinutes: minutes, servedPercent } = cases[fleet.share === 1 ? "1.0" : "0.22"];
  const cellWidth = plotWidth / buses.length, cellHeight = plotHeight / trains.length;
  const x = (count) => left + (buses.indexOf(count) + 0.5) * cellWidth;
  const y = (count) => top + plotHeight - (trains.indexOf(count) + 0.5) * cellHeight;
  mapScale = { left, top, cellWidth, cellHeight, minutes, servedPercent, x, y };

  const canvas = document.createElement("canvas");
  canvas.width = buses.length;
  canvas.height = trains.length;
  canvas.style.cssText = `left:${left}px;top:${top}px;width:${plotWidth}px;height:${plotHeight}px`;
  const context = canvas.getContext("2d"), colors = MAP_LIMITS.map((_, i) => css(`--map-${i}`));
  minutes.forEach((row, t) => row.forEach((value, b) => {
    context.fillStyle = colors[mapClass(value)];
    context.fillRect(b, trains.length - 1 - t, 1, 1);
  }));

  const svg = svgNode("svg", { height, viewBox: `0 0 ${width} ${height}`, role: "img", "aria-label": "Heatmap of average trip time by number of trains and buses. The sliders choose the same fleets." });
  for (const count of [20, 40, 60, 80]) svg.append(svgNode("text", { x: left - 8, y: y(count) + 4, "text-anchor": "end" }, count));
  for (const count of [50, 100, 200, 300, 400]) svg.append(svgNode("text", { x: x(count), y: height - 26, "text-anchor": count === 400 ? "end" : "middle" }, count));
  svg.append(svgNode("text", { x: left + plotWidth / 2, y: height - 4, "text-anchor": "middle" }, "Number of buses"));
  svg.append(svgNode("text", { x: 10, y: top + plotHeight / 2, "text-anchor": "middle", transform: `rotate(-90 10 ${top + plotHeight / 2})` }, "Number of trains"));
  // Outline of the fleets that meet the travel time target
  let edge = "";
  const inside = (t, b) => minutes[t]?.[b] <= target.minutes;
  minutes.forEach((row, t) => row.forEach((_, b) => {
    if (!inside(t, b)) return;
    const x0 = left + b * cellWidth, y0 = top + plotHeight - (t + 1) * cellHeight;
    if (b > 0 && !inside(t, b - 1)) edge += `M${x0} ${y0}v${cellHeight}`;
    if (b < buses.length - 1 && !inside(t, b + 1)) edge += `M${x0 + cellWidth} ${y0}v${cellHeight}`;
    if (t > 0 && !inside(t - 1, b)) edge += `M${x0} ${y0 + cellHeight}h${cellWidth}`;
    if (t < trains.length - 1 && !inside(t + 1, b)) edge += `M${x0} ${y0}h${cellWidth}`;
  }));
  svg.append(svgNode("path", { d: edge, fill: "none", stroke: "#191919", "stroke-width": 1.5, "stroke-linecap": "square" }));
  const best = bestFleet();
  svg.append(svgNode("circle", { cx: x(best.buses), cy: y(best.trains), r: 11, fill: "none", stroke: "#fff", "stroke-width": 5 }));
  svg.append(svgNode("circle", { cx: x(best.buses), cy: y(best.trains), r: 11, fill: "none", stroke: "#191919", "stroke-width": 2 }));
  svg.append(svgNode("circle", { cx: x(fleet.buses), cy: y(fleet.trains), r: 7, fill: "var(--mark)", stroke: "#fff", "stroke-width": 2.5 }));
  box.querySelector("canvas")?.remove();
  box.querySelector("svg")?.remove();
  box.prepend(canvas, svg);
}

function fleetAt(event) {
  const box = $("fleet-map").getBoundingClientRect(), { left, top, cellWidth, cellHeight } = mapScale;
  const column = Math.floor((event.clientX - box.left - left) / cellWidth);
  const row = data.trains.length - 1 - Math.floor((event.clientY - box.top - top) / cellHeight);
  return column >= 0 && column < data.buses.length && row >= 0 && row < data.trains.length ? { row, column } : null;
}
$("fleet-map").addEventListener("pointermove", (event) => {
  const cell = fleetAt(event);
  if (!cell) return mapTip.hide();
  const trains = data.trains[cell.row], buses = data.buses[cell.column];
  const rows = [
    ["Trains", trains],
    ["Buses", buses],
    ["Average trip time", `${mapScale.minutes[cell.row][cell.column].toFixed(1)} min`],
    ["Lowest daily completion", `${mapScale.servedPercent[cell.row][cell.column]}%`],
    ["Hourly operating cost", `$${whole.format(fleetCost({ trains, buses }))}`],
  ];
  const table = document.createElement("table");
  for (const [name, value] of rows) {
    const row = table.insertRow();
    row.insertCell().textContent = name;
    row.insertCell().textContent = value;
  }
  mapTip.show(table, mapScale.x(buses), mapScale.y(trains));
});
$("fleet-map").addEventListener("pointerleave", () => mapTip.hide());
$("fleet-map").addEventListener("click", (event) => {
  const cell = fleetAt(event);
  if (cell) setFleet({ trains: data.trains[cell.row], buses: data.buses[cell.column] });
});

$("map-legend").replaceChildren(...MAP_NAMES.map((name, i) => {
  const item = document.createElement("li"), key = document.createElement("i");
  key.style.background = `var(--map-${i})`;
  item.append(key, name);
  return item;
}));

/* Start */

let lastWidth = innerWidth;
addEventListener("resize", () => {
  if (innerWidth === lastWidth) return;
  lastWidth = innerWidth;
  drawMap();
  if (result) { drawWaiting(); prepareLine(); }
});
matchMedia("(prefers-color-scheme: dark)").addEventListener("change", drawMap);
addEventListener("hashchange", () => { readAddress(); setFleet({}); });

readAddress();
drawLine();
setPlaying(playing);
setFleet({});
