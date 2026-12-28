public class BatchServerQueue {
    static final double BASE_DWELL_SECONDS = 20.0;

    private final LoopingQueue<Station> stationQueue;
    private final Queue<Job> currentPassengers;
    private Station currentStation;
    private final VehicleInfo trainInfo;
    private int completedJobs = 0;
    private double totalServiceTime = 0.0;
    private double longestServiceTime = 0.0;

    public int passengerCount() { return currentPassengers.getLength(); }

    public int getCompletedJobs() { return completedJobs; }
    public double getTotalServiceTime() { return totalServiceTime; }
    public double getLongestServiceTime() { return longestServiceTime; }

    public Station getCurrentStation() { return currentStation; }

    public BatchServerQueue(VehicleInfo vehicleInfo, LoopingQueue<Station> stationQueue) {
        this.stationQueue = stationQueue;
        currentPassengers = new Queue<>();
        trainInfo = vehicleInfo;
        currentStation = null;
    }

    private double getStationDistance(String stationName) {
        for(CityInfoHolder c : stationQueue.getStationNames()) {
            if(c.getName().equals(stationName)) {
                return c.getDistanceFromOrigin();
            }
        }
        return -1;
    }

    /** Station this train will reach next. */
    public Station getNextStation() { return stationQueue.peek(); }

    /** Identifies the platform at the next station: one per direction, and a single one at each terminus. */
    public String getNextPlatform() {
        String side = stationQueue.isAtEnd() ? "terminus" : stationQueue.getDirection() ? "outbound" : "inbound";
        return getNextStation().getName() + "/" + side;
    }

    /** Minutes of travel between the current station and the next one. */
    public double getTravelTimeToNextStation() {
        double distance = Math.abs(getNextStation().getDistanceFromOriginStation() - currentStation.getDistanceFromOriginStation());
        return (distance / trainInfo.getVehicleSpeed()) * 60;
    }

    /**
     * Serves the next station at the given time: passengers get off first, then others board.
     *
     * @return Dwell time in minutes; the train can depart at time + dwell
     */
    public double stopAtStation(double time) {
        currentStation = stationQueue.dequeue();
        double stationDistanceFromOrigin = currentStation.getDistanceFromOriginStation();

        int passengersAlighting = alightPassengers(time);
        int passengersBoarding = 0;
        int capacityLeft = trainInfo.getVehicleCapacity() - currentPassengers.getLength();
        boolean direction = stationQueue.getDirection();

        // Board passengers whose destination lies ahead; everyone else keeps their place in line
        Queue<Job> passedOver = new Queue<>();
        while (capacityLeft > 0 && !currentStation.stationWaiters.isQueueEmpty()) {
            Job job = currentStation.stationWaiters.dequeue();
            double destinationDistance = getStationDistance(job.getDestStation());
            boolean destinationAhead = direction ? destinationDistance > stationDistanceFromOrigin
                                                 : destinationDistance < stationDistanceFromOrigin;
            if (destinationAhead) {
                currentPassengers.enqueue(job);
                capacityLeft--;
                passengersBoarding++;
            } else {
                passedOver.enqueue(job);
            }
        }
        currentStation.stationWaiters.putBackInFront(passedOver);

        // Calculate dwell time based on passenger activity
        // Base dwell time: 20 seconds
        // Additional time: 0.05 seconds per boarding passenger, 0.03 seconds per alighting passenger
        // (Simulates parallel boarding through multiple doors - effectively ~10 doors working simultaneously)
        double boardingTime = passengersBoarding * 0.05; // seconds per passenger (parallel boarding)
        double alightingTime = passengersAlighting * 0.03; // seconds per passenger (parallel alighting)
        double totalDwellTime = BASE_DWELL_SECONDS + boardingTime + alightingTime;

        return totalDwellTime / 60.0;
    }

    /** Completes the trip of every passenger whose destination is the current station. */
    private int alightPassengers(double time) {
        int alighted = 0;
        int onBoard = currentPassengers.getLength();
        for (int i = 0; i < onBoard; i++) {
            Job job = currentPassengers.dequeue();
            if (!currentStation.getName().equals(job.getDestStation())) {
                currentPassengers.enqueue(job);
                continue;
            }
            job.complete(time);
            double serviceTime = time - job.getTimeOfCreation();
            totalServiceTime += serviceTime;
            longestServiceTime = Math.max(longestServiceTime, serviceTime);
            completedJobs++;
            alighted++;
        }
        return alighted;
    }

    public String toString() { return "Stopping at " + currentStation.getName() + ". Number of passengers: " + passengerCount(); }

    public static UnitTestResult UnitTest() {
        UnitTestResult result = new UnitTestResult("BatchServerQueue");

        // Test 1: Initialization
        try {
            VehicleInfo vehicleInfo = new VehicleInfo(50, 1, 10); // Capacity=50, Count=1, Speed=10
            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(new Station("A", 0, 100, null, CommuteDemand.StationDemand.none(), 1)); // Name, Distance, Pop, Workers, BusInfo
            stations.enqueue(new Station("B", 10, 200, null, CommuteDemand.StationDemand.none(), 1));
            BatchServerQueue queue = new BatchServerQueue(vehicleInfo, stations);
            assert queue.getCurrentStation() == null;
            assert queue.passengerCount() == 0;
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 2: Time Calculation Between Stations
        try {
            VehicleInfo vehicleInfo = new VehicleInfo(50, 1, 50); // Speed=50 km/h
            VehicleInfo busInfo = new VehicleInfo(10, 5, 50);
            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(new Station("A", 10, 0, busInfo, CommuteDemand.StationDemand.none(), 1));
            stations.enqueue(new Station("B", 30, 0, busInfo, CommuteDemand.StationDemand.none(), 1));
            BatchServerQueue queue = new BatchServerQueue(vehicleInfo, stations);

            double dwell = queue.stopAtStation(0.0);
            assert Math.abs(dwell - 20.0 / 60.0) < 1e-9 : "Empty stop should take the 20 second base dwell, got " + dwell;
            assert Math.abs(queue.getTravelTimeToNextStation() - 24.0) < 1e-9; // (30-10)/50 * 60 = 24
            queue.stopAtStation(24.0);
            assert Math.abs(queue.getTravelTimeToNextStation() - 24.0) < 1e-9; // Turns around: B back to A
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 3: Loading Passengers Up To Capacity
        try {
            VehicleInfo vehicleInfo = new VehicleInfo(2, 1, 50); // Capacity=2
            Station stationA = new Station("A", 0, 0, null, CommuteDemand.StationDemand.none(), 1);
            stationA.stationWaiters.enqueue(new Job(0.0, "A", "B"));
            stationA.stationWaiters.enqueue(new Job(0.0, "A", "C"));
            stationA.stationWaiters.enqueue(new Job(0.0, "A", "B"));

            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(stationA);
            stations.enqueue(new Station("B", 10, 0, null, CommuteDemand.StationDemand.none(), 1));
            stations.enqueue(new Station("C", 20, 0, null, CommuteDemand.StationDemand.none(), 1));

            BatchServerQueue queue = new BatchServerQueue(vehicleInfo, stations);
            queue.stopAtStation(0.0);

            assert queue.passengerCount() == 2 : "Expected 2 passengers, got " + queue.passengerCount();
            assert stationA.stationWaiters.getLength() == 1 : "Expected 1 waiter remaining";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 4: Unloading Passengers At Destination
        try {
            VehicleInfo busInfo = new VehicleInfo(10, 5, 50);
            Station stationA = new Station("A", 0, 0, busInfo, CommuteDemand.StationDemand.none(), 1);
            Station stationB = new Station("B", 10, 0, busInfo, CommuteDemand.StationDemand.none(), 1);
            Job job1 = new Job(0.0, "A", "B");
            Job job2 = new Job(0.0, "A", "C");

            stationA.stationWaiters.enqueue(job1);
            stationA.stationWaiters.enqueue(job2);

            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(stationA);
            stations.enqueue(stationB);
            stations.enqueue(new Station("C", 20, 0, busInfo, CommuteDemand.StationDemand.none(), 1));

            BatchServerQueue queue = new BatchServerQueue(new VehicleInfo(10, 1, 50), stations);
            queue.stopAtStation(0.0); // Load all 2 passengers (capacity=10)
            queue.stopAtStation(12.0); // Stop at B

            assert queue.passengerCount() == 1 : "Expected 1 passenger remaining";
            assert job1.getServiceEndTime() == 12.0 : "Job1 should complete at 12.0";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 5: Passengers get off before others board, so a full train can reuse freed seats
        try {
            Station stationA = new Station("A", 0, 0, null, CommuteDemand.StationDemand.none(), 1);
            Station stationB = new Station("B", 10, 0, null, CommuteDemand.StationDemand.none(), 1);
            Station stationC = new Station("C", 20, 0, null, CommuteDemand.StationDemand.none(), 1);
            stationA.stationWaiters.enqueue(new Job(0.0, "A", "B"));
            stationB.stationWaiters.enqueue(new Job(0.0, "B", "C"));

            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(stationA);
            stations.enqueue(stationB);
            stations.enqueue(stationC);

            BatchServerQueue queue = new BatchServerQueue(new VehicleInfo(1, 1, 50), stations);
            queue.stopAtStation(0.0);
            queue.stopAtStation(12.0);
            assert queue.getCompletedJobs() == 1 : "Passenger for B should have got off";
            assert queue.passengerCount() == 1 : "Passenger waiting at B should have boarded";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        // Test 6: Passengers never board a train going the wrong way, and keep their place in line
        try {
            Station stationA = new Station("A", 0, 0, null, CommuteDemand.StationDemand.none(), 1);
            Station stationB = new Station("B", 10, 0, null, CommuteDemand.StationDemand.none(), 1);
            Station stationC = new Station("C", 20, 0, null, CommuteDemand.StationDemand.none(), 1);
            Job toA = new Job(0.0, "B", "A");
            Job toC = new Job(1.0, "B", "C");
            Job alsoToA = new Job(2.0, "B", "A");
            stationB.stationWaiters.enqueue(toA);
            stationB.stationWaiters.enqueue(toC);
            stationB.stationWaiters.enqueue(alsoToA);

            LoopingQueue<Station> stations = new LoopingQueue<>();
            stations.enqueue(stationA);
            stations.enqueue(stationB);
            stations.enqueue(stationC);

            BatchServerQueue queue = new BatchServerQueue(new VehicleInfo(10, 1, 50), stations);
            queue.stopAtStation(0.0);
            queue.stopAtStation(12.0); // Heading for C
            assert queue.passengerCount() == 1 : "Only the passenger for C should board";
            assert stationB.stationWaiters.dequeue() == toA && stationB.stationWaiters.dequeue() == alsoToA : "Line order changed";
            result.recordNewTask(true);
        } catch (AssertionError e) {
            result.recordNewTask(false);
        }

        return result;
    }
}
