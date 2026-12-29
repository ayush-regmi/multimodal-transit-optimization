// JavaScript version of the Java simulation in ../src. It uses the same random number generator,
// so the same fleet and seed give the same results. sim.test.js checks this against csv/results.csv.

const TRAIN_CAPACITY = 1000;
const TRAIN_SPEED = 80; // km/h between stops
const BUS_CAPACITY = 50;
const BUS_SPEED = 20; // km/h between stops
const MIN_HEADWAY = 1.5; // Minutes between trains using the same platform
const BASE_DWELL_SECONDS = 20;
const GENERATION_CUTOFF = 1440; // Passengers appear for one day
export const DURATION = 1680; // Vehicles run 4 more hours so trips can finish

// Departure times from home to work: ACS 2020-2024 table B08302, as in CommuteDemand.java
const DEPARTURE_BIN_START = [0, 300, 330, 360, 390, 420, 450, 480, 510, 540, 600, 660, 720, 960, 1440];
const DEPARTURE_BIN_COUNT = [14430, 11617, 11643, 25467, 26228, 50567, 47746, 71492, 51804, 49608, 16955, 7203, 27552, 17105];
const RETURN_DELAY = 540; // Minutes between leaving for work and heading home

const departuresPerMinute = new Float64Array(1440);
{
  const total = DEPARTURE_BIN_COUNT.reduce((a, b) => a + b);
  DEPARTURE_BIN_COUNT.forEach((count, bin) => {
    const start = DEPARTURE_BIN_START[bin], end = DEPARTURE_BIN_START[bin + 1];
    for (let minute = start; minute < end; minute++) departuresPerMinute[minute] = count / total / (end - start);
  });
}
const peakDepartures = Math.max(...departuresPerMinute);
const departureShare = (time) => departuresPerMinute[((Math.floor(time) % 1440) + 1440) % 1440];

/** Same number sequence as java.util.Random. The 48-bit state is kept as two 24-bit halves. */
class JavaRandom {
  constructor(seed) {
    const state = (BigInt(seed) ^ 0x5DEECE66Dn) & ((1n << 48n) - 1n);
    this.high = Number(state >> 24n);
    this.low = Number(state & 0xFFFFFFn);
  }
  /** Advances the state: state * 0x5DEECE66D + 0xB, modulo 2^48. Every product stays below 2^53. */
  step() {
    const low = this.low * 0xECE66D + 0xB;
    const carry = (low / 0x1000000) | 0;
    const high = this.high * 0xECE66D + this.low * 0x5DE + carry;
    this.low = low - carry * 0x1000000;
    this.high = high - ((high / 0x1000000) | 0) * 0x1000000;
  }
  nextInt() { this.step(); return (this.high * 0x100 + (this.low >> 16)) | 0; }
  nextDouble() {
    this.step();
    const first = this.high * 4 + (this.low >> 22); // Top 26 bits
    this.step();
    const second = this.high * 8 + (this.low >> 21); // Top 27 bits
    return (first * 0x8000000 + second) / 0x20000000000000;
  }
  nextLong() {
    const high = BigInt(this.nextInt()), low = BigInt(this.nextInt());
    return BigInt.asIntN(64, (high << 32n) + low);
  }
}

/** Compensated sum, as Java streams do it. */
function sum(values) {
  let total = 0, error = 0;
  for (const value of values) {
    const term = value - error, next = total + term;
    error = next - total - term;
    total = next;
  }
  return total - error;
}

/** First-in, first-out list. */
class Queue {
  items = [];
  head = 0;
  get length() { return this.items.length - this.head; }
  peek() { return this.items[this.head]; }
  push(item) { this.items.push(item); }
  shift() {
    const item = this.items[this.head++];
    if (this.head > 4096 && this.head * 2 > this.items.length) {
      this.items = this.items.slice(this.head);
      this.head = 0;
    }
    return item;
  }
  /** Returns items to the front, keeping their order. */
  putBack(items) {
    if (items.length > this.head) {
      this.items = items.concat(this.items.slice(this.head));
      this.head = 0;
    } else {
      this.head -= items.length;
      for (let i = 0; i < items.length; i++) this.items[this.head + i] = items[i];
    }
  }
}

/** Events in order of time; ties keep the order in which trains were scheduled. */
class EventQueue {
  heap = [];
  before(a, b) { return a.time < b.time || (a.time === b.time && a.order < b.order); }
  peek() { return this.heap[0]; }
  push(event) {
    const heap = this.heap;
    let i = heap.push(event) - 1;
    while (i > 0) {
      const parent = (i - 1) >> 1;
      if (!this.before(event, heap[parent])) break;
      heap[i] = heap[parent];
      i = parent;
    }
    heap[i] = event;
  }
  pop() {
    const heap = this.heap, top = heap[0], last = heap.pop();
    if (heap.length) {
      let i = 0;
      for (;;) {
        let child = 2 * i + 1;
        if (child >= heap.length) break;
        if (child + 1 < heap.length && this.before(heap[child + 1], heap[child])) child++;
        if (!this.before(heap[child], last)) break;
        heap[i] = heap[child];
        i = child;
      }
      heap[i] = last;
    }
    return top;
  }
}

/** Trips that start at each station: residents leaving for work, and workers going home. */
function buildDemand(stations, share) {
  const trips = stations.map((from, home) => {
    let reachable = 0;
    stations.forEach((s, work) => { if (work !== home) reachable += s.inboundWorkers; });
    return stations.map((to, work) => (work === home || !reachable ? 0
      : from.outboundCommuters * (to.inboundWorkers / reachable) * share));
  });
  return stations.map((_, i) => {
    const toWork = trips[i], toHome = trips.map((row) => row[i]);
    const workTrips = sum(toWork), homeTrips = sum(toHome);
    return { toWork, toHome, workTrips, homeTrips, dailyTrips: workTrips + homeTrips };
  });
}

function pickWeighted(weights, total, random) {
  let draw = random.nextDouble() * total, last = -1;
  for (let i = 0; i < weights.length; i++) {
    if (weights[i] <= 0) continue;
    last = i;
    draw -= weights[i];
    if (draw < 0) break;
  }
  return last;
}

/** Shares buses between stations in proportion to the trips that start there, with at least one each. */
export function distributeBuses(trips, total) {
  const all = sum(trips);
  const buses = trips.map((t) => Math.round(total * (t / all)));
  const difference = total - buses.reduce((a, b) => a + b);
  const busiest = trips.map((_, i) => i).sort((a, b) => trips[b] - trips[a]);
  for (let i = 0; i < Math.abs(difference); i++) {
    const station = busiest[i % busiest.length];
    buses[station] = Math.max(0, buses[station] + Math.sign(difference));
  }
  if (total >= trips.length) {
    for (let i = 0; i < buses.length; i++) {
      if (buses[i] > 0) continue;
      buses[i] = 1;
      buses[buses.indexOf(Math.max(...buses))]--;
    }
  }
  return buses;
}

/** Minutes for one bus run: driving the route plus 4 stops of 15 seconds. */
function busRouteTime({ population, distance }) {
  let km = 2 + 3 * Math.min(1, population / 700000);
  if (distance > 50) km *= 0.9;
  else if (distance < 20) km *= 1.2;
  return (Math.max(1.5, Math.min(6, km)) / BUS_SPEED) * 60 + 1;
}

class Station {
  constructor(info, index, demand, buses, seed) {
    Object.assign(this, { index, demand, buses, distance: info.distance });
    this.random = new JavaRandom(seed);
    this.routeTime = busRouteTime(info);
    this.maxRate = demand.dailyTrips * peakDepartures;
    this.nextCandidate = this.sampleGap();
    this.nextBus = 0;
    this.busStop = new Queue();
    this.platform = new Queue();
    this.generated = 0;
    // Change in the number of people waiting, per minute
    this.busStopChange = new Int32Array(DURATION + 2);
    this.platformChange = new Int32Array(DURATION + 2);
  }
  sampleGap() { return -(1 / this.maxRate) * Math.log(this.random.nextDouble()); }

  pickDestination(time) {
    const { toWork, toHome, workTrips, homeTrips } = this.demand;
    const draw = this.random.nextDouble() * this.maxRate;
    const workRate = workTrips * departureShare(time);
    if (draw < workRate) return pickWeighted(toWork, workTrips, this.random);
    if (draw < workRate + homeTrips * departureShare(time - RETURN_DELAY)) return pickWeighted(toHome, homeTrips, this.random);
    return -1;
  }

  /** Creates passengers and runs the feeder buses up to the given time. */
  advanceTo(time) {
    const end = Math.min(time, GENERATION_CUTOFF);
    while (this.nextCandidate < end) {
      const destination = this.pickDestination(this.nextCandidate);
      if (destination >= 0) {
        this.busStop.push({ created: this.nextCandidate, destination, busLeft: 0, atPlatform: 0, boarded: 0 });
        this.busStopChange[Math.floor(this.nextCandidate)]++;
        this.generated++;
      }
      this.nextCandidate += this.sampleGap();
    }
    if (this.buses <= 0) return;
    while (this.nextBus + this.routeTime <= time) {
      const arrival = this.nextBus + this.routeTime;
      let seats = BUS_CAPACITY;
      while (seats > 0 && this.busStop.length && this.busStop.peek().created <= this.nextBus) {
        const passenger = this.busStop.shift();
        passenger.busLeft = this.nextBus;
        passenger.atPlatform = arrival;
        this.busStopChange[Math.floor(this.nextBus)]--;
        this.platformChange[Math.floor(arrival)]++;
        this.platform.push(passenger);
        seats--;
      }
      this.nextBus += this.routeTime / this.buses;
    }
  }
}

class Train {
  constructor() {
    this.position = 0; // Next station
    this.outbound = true;
    this.passengers = [];
    this.completed = 0;
    this.totalTime = 0;
    this.longest = 0;
    this.stops = []; // [arrival, departure, station, passengers on board] for the animation
  }
  /** Moves to the next station and picks the one after it, turning round at the ends. */
  takeStop(last) {
    const here = this.position;
    if (here === last) this.outbound = false;
    else if (here === 0) this.outbound = true;
    this.position += this.outbound ? 1 : -1;
    return here;
  }
}

/** Simulates one day. Returns the results plus what the page needs to draw them. */
export function simulate({ stations: info, trains: trainCount, buses, share, seed = 1 }) {
  const last = info.length - 1;
  const demand = buildDemand(info, share);
  const busCounts = distributeBuses(demand.map((d) => d.dailyTrips), buses);
  const seeds = new JavaRandom(seed);
  const stations = info.map((s, i) => new Station(s, i, demand[i], busCounts[i], seeds.nextLong()));
  const travelTime = (a, b) => (Math.abs(stations[a].distance - stations[b].distance) / TRAIN_SPEED) * 60;

  // Spread the trains evenly over one round trip
  const stopTime = [0];
  const route = new Train();
  let previous = route.takeStop(last);
  for (let stop = 1; stop <= 2 * last; stop++) {
    const next = route.takeStop(last);
    stopTime.push(stopTime[stop - 1] + BASE_DWELL_SECONDS / 60 + travelTime(next, previous));
    previous = next;
  }
  const events = new EventQueue();
  const trains = Array.from({ length: trainCount }, (_, i) => {
    const train = new Train();
    const start = (i * stopTime[2 * last]) / trainCount;
    let stop = 0;
    while (stopTime[stop] < start) { train.takeStop(last); stop++; }
    events.push({ time: stopTime[stop] - start, order: i, train });
    return train;
  });

  let order = trainCount;
  const platformFreeAt = new Map();
  const stages = [0, 0, 0, 0]; // Minutes spent by completed trips: bus stop, bus, platform, train

  while (events.peek().time <= DURATION) {
    const event = events.pop();
    const { train, time } = event;
    const next = train.position;
    const platform = next === 0 || next === last ? next : train.outbound ? next + 100 : next + 200;

    // Wait outside the station until the platform is free, keeping the place in line
    const freeAt = platformFreeAt.get(platform) ?? 0;
    if (time < freeAt) {
      events.push({ time: freeAt, order: event.order, train });
      continue;
    }

    const station = stations[next];
    station.advanceTo(time);
    train.takeStop(last);

    // Passengers get off first
    const staying = [];
    for (const p of train.passengers) {
      if (p.destination !== next) { staying.push(p); continue; }
      const minutes = time - p.created;
      train.totalTime += minutes;
      train.longest = Math.max(train.longest, minutes);
      train.completed++;
      stages[0] += p.busLeft - p.created;
      stages[1] += p.atPlatform - p.busLeft;
      stages[2] += p.boarded - p.atPlatform;
      stages[3] += time - p.boarded;
    }
    const alighting = train.passengers.length - staying.length;

    // Then others board if their destination lies ahead; the rest keep their place in line
    const passedOver = [];
    let boarding = 0;
    while (staying.length < TRAIN_CAPACITY && station.platform.length) {
      const p = station.platform.shift();
      if (train.outbound ? p.destination > next : p.destination < next) {
        p.boarded = time;
        station.platformChange[Math.floor(time)]--;
        staying.push(p);
        boarding++;
      } else passedOver.push(p);
    }
    station.platform.putBack(passedOver);
    train.passengers = staying;

    const departure = time + (BASE_DWELL_SECONDS + boarding * 0.05 + alighting * 0.03) / 60;
    train.stops.push([time, departure, next, staying.length]);
    platformFreeAt.set(platform, Math.max(departure, time + MIN_HEADWAY));
    events.push({ time: departure + travelTime(next, train.position), order: order++, train });
  }
  for (const station of stations) station.advanceTo(DURATION);

  const completed = trains.reduce((n, t) => n + t.completed, 0);
  const runningTotal = (changes) => {
    let count = 0;
    return changes.subarray(0, DURATION + 1).map((change) => (count += change));
  };
  return {
    averageMinutes: completed ? sum(trains.map((t) => t.totalTime)) / completed : 0,
    longestMinutes: Math.max(...trains.map((t) => t.longest)),
    completed,
    generated: stations.reduce((n, s) => n + s.generated, 0),
    stageMinutes: stages.map((minutes) => (completed ? minutes / completed : 0)),
    waitingAtBusStops: stations.map((s) => runningTotal(s.busStopChange)),
    waitingForTrains: stations.map((s) => runningTotal(s.platformChange)),
    trainStops: trains.map((t) => t.stops),
  };
}
