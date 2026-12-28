import java.util.Random;

public class Station {
    private String name;
    private double distanceFromOriginStation; //In kilometers
    private int population;
    private VehicleInfo busInfo;
    public Queue<Job> stationWaiters;

    private final CommuteDemand.StationDemand demand;
    private Queue<Job> busStopWaiters = new Queue<>();
    private Random r;

    private long jobsGenerated = 0;
    private long jobsPickedUpByBuses = 0;

    // Passenger arrivals stop after one day; vehicles keep running to clear the queues
    private static final double GENERATION_CUTOFF = 1440.0;

    private final ExponentialDistribution candidateArrivals; // null when the station has no demand
    private double nextCandidateArrival;
    private double nextBusDeparture = 0.0;

    public String getName() { return name; }
    public int getPopulation() { return population; }
    public double getDistanceFromOriginStation() { return distanceFromOriginStation; }

    public long getJobsGenerated() { return jobsGenerated; }
    public long getJobsPickedUpByBuses() { return jobsPickedUpByBuses; }

    public Station(String stationName, double originDistance, int pop, VehicleInfo busInfoIn, CommuteDemand.StationDemand demand, long seed) {
        r = new Random(seed);
        name = stationName;
        distanceFromOriginStation = originDistance;
        population = pop;
        busInfo = busInfoIn;
        stationWaiters = new Queue<Job>();
        this.demand = demand;

        double maxRate = demand.getMaxRate();
        candidateArrivals = maxRate > 0 ? new ExponentialDistribution(maxRate, r) : null;
        nextCandidateArrival = maxRate > 0 ? candidateArrivals.sample() : Double.POSITIVE_INFINITY;
    }

    /**
     * Creates the passengers who reach this station's bus stops up to the given time.
     *
     * Arrivals follow a Poisson process whose rate varies over the day, sampled by thinning:
     * candidates are drawn at the maximum rate and kept with probability (current rate / maximum rate).
     * The next candidate is remembered between calls, so the passengers generated depend only on
     * the seed and not on how often this method is called.
     */
    private void generateBusStopWaiters(double untilTime) {
        double endTime = Math.min(untilTime, GENERATION_CUTOFF);
        while (nextCandidateArrival < endTime) {
            String destination = demand.pickDestination(nextCandidateArrival, r);
            if (destination != null) {
                busStopWaiters.enqueue(new Job(nextCandidateArrival, getName(), destination));
                jobsGenerated++;
            }
            nextCandidateArrival += candidateArrivals.sample();
        }
    }

    /**
     * Brings this station up to the given time: generates passengers and runs its feeder buses.
     *
     * Buses are spaced evenly around the route, so one departs every (route time / number of buses).
     * A bus takes passengers already waiting when it departs and delivers them to the train
     * station one route time later. Bus departure times carry over between calls.
     */
    public void advanceTo(double time) {
        generateBusStopWaiters(time);
        if (busInfo == null || busInfo.getNumVehicles() <= 0) return;

        double routeTime = getBusRouteTime();
        double departureInterval = routeTime / busInfo.getNumVehicles();

        while (nextBusDeparture + routeTime <= time) {
            int boarded = 0;
            while (boarded < busInfo.getVehicleCapacity() && !busStopWaiters.isQueueEmpty()
                    && busStopWaiters.current.value.getTimeOfCreation() <= nextBusDeparture) {
                stationWaiters.enqueue(busStopWaiters.dequeue());
                boarded++;
            }
            jobsPickedUpByBuses += boarded;
            nextBusDeparture += departureInterval;
        }
    }

    /** Minutes a bus needs for one run: driving the route plus 4 stops of 15 seconds each. */
    private double getBusRouteTime() {
        double drivingTime = (calculateBusRouteDistance() / busInfo.getVehicleSpeed()) * 60;
        double stopTime = (15.0 * 4.0) / 60.0;
        return drivingTime + stopTime;
    }

    /**
     * Calculates realistic bus route distance based on station characteristics.
     * Larger stations (more population) have larger service areas, so longer bus routes.
     *
     * @return Average bus route distance in kilometers
     */
    private double calculateBusRouteDistance() {
        // Base distance: 2 km for small stations
        // Scale with population: larger stations have more bus stops and longer routes
        // Typical local bus route to train station: 2-5 km

        double baseDistance = 2.0; // km
        double maxDistance = 5.0; // km

        // Normalize population to 0-1 scale (using a reasonable max population)
        // Assuming max population around 700k (DC), scale accordingly
        double maxPopulation = 700000.0;
        double populationFactor = Math.min(1.0, (double) population / maxPopulation);

        // Calculate distance: base + (max - base) * population factor
        double routeDistance = baseDistance + (maxDistance - baseDistance) * populationFactor;

        // Stations beyond 50 km from Frederick are close to DC, where stops are dense and routes short.
        // Stations near Frederick serve spread-out suburbs with longer routes.
        if (distanceFromOriginStation > 50) {
            routeDistance *= 0.9;
        } else if (distanceFromOriginStation < 20) {
            routeDistance *= 1.2;
        }

        // Ensure within reasonable bounds
        return Math.max(1.5, Math.min(6.0, routeDistance));
    }

    public static UnitTestResult UnitTest() {
        UnitTestResult result = new UnitTestResult("Station");

        CommuteDemand.StationDemand noDemand = CommuteDemand.StationDemand.none();

        // Test 1: Constructor initializes fields correctly
        try {
            Station station = new Station("TestStation", 5.5, 2000, new VehicleInfo(20, 10, 30), noDemand, 1);
            assert station.getName().equals("TestStation") : "Name not initialized correctly";
            assert station.getDistanceFromOriginStation() == 5.5 : "Distance not initialized correctly";
            assert station.getPopulation() == 2000 : "Population not initialized correctly";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 2: Without demand no passengers appear
        try {
            Station station = new Station("Test", 0, 1000, new VehicleInfo(10, 5, 50), noDemand, 1);
            station.advanceTo(1680.0);
            assert station.getJobsGenerated() == 0 : "No passengers expected";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 3: The same seed gives the same passengers, however often the station is updated
        try {
            CommuteDemand.StationDemand demand = new CommuteDemand(java.util.List.of(
                    new Config.StationConfig("Test", 0, 1000, 5000, 5000),
                    new Config.StationConfig("Other", 10, 1000, 5000, 5000)), 1.0).forStation(0);
            Station oneStep = new Station("Test", 0, 1000, new VehicleInfo(10, 5, 50), demand, 7);
            Station manySteps = new Station("Test", 0, 1000, new VehicleInfo(10, 5, 50), demand, 7);
            oneStep.advanceTo(600.0);
            for (int t = 1; t <= 600; t++) manySteps.advanceTo(t);
            assert oneStep.getJobsGenerated() > 0 : "No passengers generated";
            assert oneStep.getJobsGenerated() == manySteps.getJobsGenerated() : "Demand depends on update frequency";
            assert oneStep.getJobsPickedUpByBuses() == manySteps.getJobsPickedUpByBuses() : "Bus trips depend on update frequency";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 4: Advancing to time zero creates no jobs
        try {
            Station station = new Station("Test", 0, 1000, new VehicleInfo(10, 5, 50), noDemand, 1);
            station.advanceTo(0.0);
            assert station.getJobsGenerated() == 0 : "No passengers should exist at time zero";
            assert station.stationWaiters.isQueueEmpty() : "stationWaiters should be empty at time zero";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 5: With more passengers than seats, every bus delivers exactly its capacity
        // Route: 2 km * 1.2 = 2.4 km at 48 km/h = 3 min driving + 1 min stops = 4 min.
        // 4 buses depart one minute apart, so by t=100 the buses that left at t=0..96 have arrived.
        try {
            Station station = new Station("Test", 0, 0, new VehicleInfo(2, 4, 48), noDemand, 1);
            for (int i = 0; i < 1000; i++) station.busStopWaiters.enqueue(new Job(0.0, "Test", "Other"));
            station.advanceTo(100.0);
            assert station.stationWaiters.getLength() == 97 * 2 : "Expected 194 delivered, got " + station.stationWaiters.getLength();
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 6: Passengers reach the station only after the bus has finished its route
        try {
            Station station = new Station("Test", 0, 0, new VehicleInfo(2, 4, 48), noDemand, 1);
            station.busStopWaiters.enqueue(new Job(0.0, "Test", "Other"));
            station.advanceTo(3.9);
            assert station.stationWaiters.isQueueEmpty() : "Passenger arrived before the bus finished its route";
            station.advanceTo(4.0);
            assert station.stationWaiters.getLength() == 1 : "Passenger should have arrived";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        return result;
    }
}
