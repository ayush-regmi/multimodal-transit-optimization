import java.util.*;

public class Simulation {
    private static final double MIN_HEADWAY = 1.5; // Minutes between trains using the same platform

    private double currentTime;
    private double smallestHeadway = Double.POSITIVE_INFINITY;
    private long trainStops = 0;
    private LoopingQueue<Station> globalStationQueue;
    VehicleInfo trainInfo;
    SimulationConfig simConfig;
    private final CommuteDemand demand;

    /** A train reaching its next station. Ties are resolved by the order trains were scheduled. */
    private record TrainArrival(double time, long order, BatchServerQueue train) implements Comparable<TrainArrival> {
        public int compareTo(TrainArrival other) {
            int byTime = Double.compare(time, other.time);
            return byTime != 0 ? byTime : Long.compare(order, other.order);
        }
    }

    public Simulation(String stationConfigFile, SimulationConfig simConfigIn) {
        simConfig = simConfigIn;
        globalStationQueue = new LoopingQueue<Station>();
        currentTime = 0.0;
        Config config = new Config();
        List<Config.StationConfig> stationConfigs = config.getStationConfigs(stationConfigFile);

        demand = new CommuteDemand(stationConfigs, simConfig.transitShare);
        double[] tripsPerStation = new double[stationConfigs.size()];
        for (int i = 0; i < tripsPerStation.length; i++) tripsPerStation[i] = demand.forStation(i).getDailyTrips();
        int[] busesPerStation = distributeBusesByDemand(tripsPerStation, simConfig.numBusses);

        Random stationSeeds = new Random(simConfig.seed);
        for(int i = 0; i < stationConfigs.size(); i++) {
            Config.StationConfig s = stationConfigs.get(i);
            globalStationQueue.enqueue(new Station(
                    s.getStationName(),
                    s.getOriginDistance(),
                    s.getPopulation(),
                    new VehicleInfo(
                            simConfig.busCapacity,
                            busesPerStation[i],
                            simConfig.busSpeed
                    ),
                    demand.forStation(i),
                    stationSeeds.nextLong()
            ));
        }
        trainInfo = new VehicleInfo(simConfig.trainCapacity, simConfig.numTrains, simConfig.trainSpeed);
    }

    /**
     * Distributes buses in proportion to the daily trips that start at each station.
     *
     * @param trips Daily trips starting at each station
     * @param totalBuses Total number of buses to distribute
     * @return Array of buses allocated to each station
     */
    private int[] distributeBusesByDemand(double[] trips, int totalBuses) {
        int[] busesPerStation = new int[trips.length];

        double totalTrips = java.util.Arrays.stream(trips).sum();

        if(totalTrips == 0) {
            // If there is no demand, distribute evenly
            int busesPerStationEven = totalBuses / trips.length;
            for(int i = 0; i < trips.length; i++) {
                busesPerStation[i] = busesPerStationEven;
            }
            // Distribute remainder
            int remainder = totalBuses % trips.length;
            for(int i = 0; i < remainder; i++) {
                busesPerStation[i]++;
            }
            return busesPerStation;
        }

        // Calculate percentage and distribute buses proportionally
        int allocatedBuses = 0;
        for(int i = 0; i < trips.length; i++) {
            double tripShare = trips[i] / totalTrips;
            busesPerStation[i] = (int) Math.round(totalBuses * tripShare);
            allocatedBuses += busesPerStation[i];
        }

        // Handle rounding differences - ensure exactly totalBuses are allocated
        int difference = totalBuses - allocatedBuses;
        if(difference != 0) {
            // Distribute remainder to the busiest stations
            // Sort indices by trips (descending)
            Integer[] indices = new Integer[trips.length];
            for(int i = 0; i < indices.length; i++) {
                indices[i] = i;
            }
            java.util.Arrays.sort(indices, (a, b) ->
                Double.compare(trips[b], trips[a]));

            // Add/subtract remainder
            for(int i = 0; i < Math.abs(difference); i++) {
                int idx = indices[i % indices.length];
                if(difference > 0) {
                    busesPerStation[idx]++;
                } else {
                    busesPerStation[idx] = Math.max(0, busesPerStation[idx] - 1);
                }
            }
        }

        // Ensure minimum of 1 bus per station (if totalBuses >= number of stations)
        if(totalBuses >= trips.length) {
            for(int i = 0; i < trips.length; i++) {
                if(busesPerStation[i] == 0) {
                    busesPerStation[i] = 1;
                    // Take one bus from the station with most buses
                    int maxBusesIdx = 0;
                    for(int j = 1; j < trips.length; j++) {
                        if(busesPerStation[j] > busesPerStation[maxBusesIdx]) {
                            maxBusesIdx = j;
                        }
                    }
                    busesPerStation[maxBusesIdx]--;
                }
            }
        }

        return busesPerStation;
    }

    /**
     * Runs the simulation for a specified duration in minutes.
     *
     * @param simulationDurationMinutes Duration of simulation in minutes (e.g., 1440 for 24 hours)
     * @return OutputDataConfig containing simulation results
     */
    public OutputDataConfig run(double simulationDurationMinutes) {
        int numStations = globalStationQueue.getLength();
        double endTime = simulationDurationMinutes;

        List<Station> allStations = new ArrayList<>();
        LoopingQueue<Station> tempQueue = globalStationQueue.cloneQueue();
        for(int i = 0; i < numStations; i++) {
            allStations.add(tempQueue.dequeue());
        }

        // Discrete-event loop: always process the earliest train arrival. Each train moves on
        // its own schedule, and stations are brought up to date just before a train serves them.
        PriorityQueue<TrainArrival> events = new PriorityQueue<>();
        List<BatchServerQueue> trains = placeTrains(allStations, events);
        long order = events.size();

        Map<String, Double> platformFreeAt = new HashMap<>();
        Map<String, Double> lastPlatformArrival = new HashMap<>();

        while (!events.isEmpty() && events.peek().time() <= endTime) {
            TrainArrival event = events.poll();
            BatchServerQueue train = event.train();
            String platform = train.getNextPlatform();

            // Wait outside the station until the platform is free, keeping the place in line
            double freeAt = platformFreeAt.getOrDefault(platform, 0.0);
            if (event.time() < freeAt) {
                events.add(new TrainArrival(freeAt, event.order(), train));
                continue;
            }

            currentTime = event.time();
            train.getNextStation().advanceTo(currentTime);
            double departureTime = currentTime + train.stopAtStation(currentTime);
            trainStops++;

            Double previousArrival = lastPlatformArrival.put(platform, currentTime);
            if (previousArrival != null) smallestHeadway = Math.min(smallestHeadway, currentTime - previousArrival);
            platformFreeAt.put(platform, Math.max(departureTime, currentTime + MIN_HEADWAY));

            events.add(new TrainArrival(departureTime + train.getTravelTimeToNextStation(), order++, train));
        }

        // Count passengers who arrived after the last train as well
        currentTime = endTime;
        for (Station station : allStations) {
            station.advanceTo(endTime);
        }

        long totalJobsGenerated = allStations.stream().mapToLong(Station::getJobsGenerated).sum();
        // collecting metrics across all trains
        int totalCompletedJobs = trains.stream().mapToInt(BatchServerQueue::getCompletedJobs).sum();
        double cumulativeServiceTime = trains.stream().mapToDouble(BatchServerQueue::getTotalServiceTime).sum();
        double avgServiceTime = totalCompletedJobs > 0 ? cumulativeServiceTime / totalCompletedJobs : 0.0;
        double longestServiceTime = trains.stream().mapToDouble(BatchServerQueue::getLongestServiceTime).max().orElse(0.0);

        return new OutputDataConfig(
                simConfig.numTrains,
                simConfig.numBusses,
                avgServiceTime,
                longestServiceTime,
                totalCompletedJobs,
                totalJobsGenerated
        );
    }

    /**
     * Spreads the trains evenly over one round trip and schedules each one's first arrival.
     */
    private List<BatchServerQueue> placeTrains(List<Station> stations, PriorityQueue<TrainArrival> events) {
        int stopsPerRoundTrip = 2 * (stations.size() - 1);

        // Scheduled time of each stop in an empty round trip, starting from the first station
        double[] stopTime = new double[stopsPerRoundTrip + 1];
        LoopingQueue<Station> route = globalStationQueue.cloneQueue();
        Station previous = route.dequeue();
        for (int stop = 1; stop <= stopsPerRoundTrip; stop++) {
            Station next = route.dequeue();
            double distance = Math.abs(next.getDistanceFromOriginStation() - previous.getDistanceFromOriginStation());
            stopTime[stop] = stopTime[stop - 1] + BatchServerQueue.BASE_DWELL_SECONDS / 60.0
                    + (distance / trainInfo.getVehicleSpeed()) * 60;
            previous = next;
        }

        List<BatchServerQueue> trains = new ArrayList<>();
        for (int i = 0; i < simConfig.numTrains; i++) {
            double position = i * stopTime[stopsPerRoundTrip] / simConfig.numTrains;
            LoopingQueue<Station> trainRoute = globalStationQueue.cloneQueue();
            int nextStop = 0;
            while (stopTime[nextStop] < position) {
                trainRoute.dequeue();
                nextStop++;
            }
            BatchServerQueue train = new BatchServerQueue(trainInfo, trainRoute);
            trains.add(train);
            events.add(new TrainArrival(stopTime[nextStop] - position, i, train));
        }
        return trains;
    }

    public static UnitTestResult UnitTest() {
        UnitTestResult result = new UnitTestResult("Simulation");
        java.io.File empty = null, small = null;
        try {
            // Legs of 25 km and 50 km at 250 km/h take 6 and 12 minutes
            empty = writeStations("a,0,0,0,0", "b,25,0,0,0", "c,75,0,0,0");
            small = writeStations("a,0,50000,10000,1000", "b,25,50000,10000,5000", "c,75,50000,4000,20000");

            // Test 1: Each train follows its own timetable instead of waiting for the slowest train.
            // Round trip = 36 min travel + 4 stops of 20 s = 37.33 min, so 10 round trips give 40 stops per train.
            Simulation twoTrains = new Simulation(empty.getPath(), new SimulationConfig(2, 100, 250, 3, 50, 75, 1));
            twoTrains.run(10 * (36 + 4 / 3.0) - 0.01);
            result.recordNewTask(twoTrains.trainStops == 2 * 40);

            // Test 2: Trains keep the minimum headway at every platform, even with far too many trains
            Simulation crowded = new Simulation(small.getPath(), new SimulationConfig(60, 100, 250, 30, 50, 75, 1));
            crowded.run(1680);
            result.recordNewTask(crowded.smallestHeadway >= MIN_HEADWAY - 1e-9);

            // Test 3: The same seed reproduces a run exactly
            OutputDataConfig first = new Simulation(small.getPath(), new SimulationConfig(6, 100, 250, 30, 50, 75, 1)).run(1680);
            OutputDataConfig second = new Simulation(small.getPath(), new SimulationConfig(6, 100, 250, 30, 50, 75, 1)).run(1680);
            result.recordNewTask(first.avgServiceTime == second.avgServiceTime
                    && first.totalCompletedJobs == second.totalCompletedJobs);

            // Test 4: Different fleets face the same passengers, and a different seed changes them
            OutputDataConfig otherFleet = new Simulation(small.getPath(), new SimulationConfig(12, 100, 250, 90, 50, 75, 1)).run(1680);
            OutputDataConfig otherSeed = new Simulation(small.getPath(), new SimulationConfig(6, 100, 250, 30, 50, 75, 2)).run(1680);
            result.recordNewTask(first.totalGeneratedJobs == otherFleet.totalGeneratedJobs
                    && first.totalGeneratedJobs != otherSeed.totalGeneratedJobs);

            // Test 5: Demand matches the model: 24,000 commuters each make a trip to work and a trip home
            result.recordNewTask(Math.abs(first.totalGeneratedJobs - 48000) < 1000);

            // Test 6: Trips can never outnumber passengers
            result.recordNewTask(otherFleet.totalCompletedJobs > 0 && otherFleet.totalCompletedJobs <= otherFleet.totalGeneratedJobs);

            // Test 7: Bus capacity and speed are not swapped
            SimulationConfig config = new SimulationConfig(1, 1000, 250, 3, 50, 75, 1);
            result.recordNewTask(config.busCapacity == 50 && config.busSpeed == 75);
        } catch (java.io.IOException e) {
            result.recordNewTask(false);
        } finally {
            if (empty != null) empty.delete();
            if (small != null) small.delete();
        }
        return result;
    }

    private static java.io.File writeStations(String... rows) throws java.io.IOException {
        java.io.File file = java.io.File.createTempFile("testStations", ".csv");
        java.nio.file.Files.writeString(file.toPath(),
                "stationName,originDistance,population,outboundCommuters,inboundWorkers\n" + String.join("\n", rows) + "\n");
        return file;
    }
}
