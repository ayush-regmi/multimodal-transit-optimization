import java.util.List;
import java.util.Random;

/**
 * Daily commuting demand between stations.
 *
 * Each commuter makes two trips: from home to work, and back again later the same day.
 * A town's commuters are split across the other stations in proportion to the workers who
 * travel into each one. Data sources and assumptions are listed in docs/data-sources.md.
 */
public class CommuteDemand {
    private static final int MINUTES_PER_DAY = 1440;

    // Departure times from home to work: ACS 2020-2024 table B08302, summed over the eight places
    private static final int[] DEPARTURE_BIN_START = {
            0, 300, 330, 360, 390, 420, 450, 480, 510, 540, 600, 660, 720, 960, MINUTES_PER_DAY };
    private static final int[] DEPARTURE_BIN_COUNT = {
            14430, 11617, 11643, 25467, 26228, 50567, 47746, 71492, 51804, 49608, 16955, 7203, 27552, 17105 };

    // Assumption: people start the trip home 9 hours after leaving for work
    static final int RETURN_DELAY = 540;

    private static final double[] DEPARTURES_PER_MINUTE = departuresPerMinute();
    private static final double PEAK_DEPARTURES_PER_MINUTE = java.util.Arrays.stream(DEPARTURES_PER_MINUTE).max().orElse(0);

    private final String[] names;
    private final double[][] trips; // trips[home][work] per day, one way

    /**
     * @param transitShare Share of commuters who use this system (1.0 = all of them)
     */
    public CommuteDemand(List<Config.StationConfig> stations, double transitShare) {
        int n = stations.size();
        names = new String[n];
        trips = new double[n][n];
        for (int home = 0; home < n; home++) {
            names[home] = stations.get(home).getStationName();
            double reachableWorkers = 0;
            for (int work = 0; work < n; work++) {
                if (work != home) reachableWorkers += stations.get(work).getInboundWorkers();
            }
            if (reachableWorkers == 0) continue;
            for (int work = 0; work < n; work++) {
                if (work == home) continue;
                double share = stations.get(work).getInboundWorkers() / reachableWorkers;
                trips[home][work] = stations.get(home).getOutboundCommuters() * share * transitShare;
            }
        }
    }

    /** Expected trips per day over the whole network, in both directions. */
    public double getTotalTrips() {
        double total = 0;
        for (int i = 0; i < names.length; i++) total += forStation(i).getDailyTrips();
        return total;
    }

    public StationDemand forStation(int station) {
        double[] toWork = trips[station].clone();
        double[] toHome = new double[names.length];
        for (int home = 0; home < names.length; home++) toHome[home] = trips[home][station];
        return new StationDemand(names, toWork, toHome);
    }

    /** Trips that start at one station: residents leaving for work and workers going home. */
    public static class StationDemand {
        private final String[] names;
        private final double[] toWork;
        private final double[] toHome;
        private final double workTrips;
        private final double homeTrips;

        private StationDemand(String[] names, double[] toWork, double[] toHome) {
            this.names = names;
            this.toWork = toWork;
            this.toHome = toHome;
            workTrips = java.util.Arrays.stream(toWork).sum();
            homeTrips = java.util.Arrays.stream(toHome).sum();
        }

        public static StationDemand none() {
            return new StationDemand(new String[0], new double[0], new double[0]);
        }

        public double getDailyTrips() { return workTrips + homeTrips; }

        /** Upper bound on the departure rate at any time, in passengers per minute. */
        public double getMaxRate() { return getDailyTrips() * PEAK_DEPARTURES_PER_MINUTE; }

        /**
         * Decides what a candidate passenger does when candidates arrive at the maximum rate.
         *
         * @return Destination station, or null if the candidate is rejected because demand is lower now
         */
        public String pickDestination(double time, Random random) {
            double draw = random.nextDouble() * getMaxRate();
            double workRate = workTrips * departureShare(time);
            if (draw < workRate) return pickWeighted(toWork, workTrips, random);
            if (draw < workRate + homeTrips * departureShare(time - RETURN_DELAY)) return pickWeighted(toHome, homeTrips, random);
            return null;
        }

        private String pickWeighted(double[] weights, double total, Random random) {
            double draw = random.nextDouble() * total;
            int lastPossible = -1;
            for (int i = 0; i < weights.length; i++) {
                if (weights[i] <= 0) continue;
                lastPossible = i;
                draw -= weights[i];
                if (draw < 0) break;
            }
            return names[lastPossible];
        }
    }

    /** Share of the day's departures for work that happen in the minute containing the given time. */
    private static double departureShare(double time) {
        return DEPARTURES_PER_MINUTE[Math.floorMod((int) Math.floor(time), MINUTES_PER_DAY)];
    }

    private static double[] departuresPerMinute() {
        double total = java.util.Arrays.stream(DEPARTURE_BIN_COUNT).sum();
        double[] perMinute = new double[MINUTES_PER_DAY];
        for (int bin = 0; bin < DEPARTURE_BIN_COUNT.length; bin++) {
            int start = DEPARTURE_BIN_START[bin], end = DEPARTURE_BIN_START[bin + 1];
            for (int minute = start; minute < end; minute++) {
                perMinute[minute] = DEPARTURE_BIN_COUNT[bin] / total / (end - start);
            }
        }
        return perMinute;
    }

    public static UnitTestResult UnitTest() {
        UnitTestResult result = new UnitTestResult("CommuteDemand");
        // A small suburb, a second suburb, and a city where most people work
        List<Config.StationConfig> stations = List.of(
                new Config.StationConfig("suburb", 0, 1000, 100, 0),
                new Config.StationConfig("town", 10, 1000, 200, 25),
                new Config.StationConfig("city", 30, 9000, 0, 75));
        CommuteDemand demand = new CommuteDemand(stations, 1.0);

        // Test 1: Commuters start at home and split by where the workers go: 100 * 25/100 and 100 * 75/100
        result.recordNewTask(Math.abs(demand.trips[0][1] - 25) < 1e-9 && Math.abs(demand.trips[0][2] - 75) < 1e-9);

        // Test 2: Nobody commutes to their own station
        result.recordNewTask(demand.trips[1][1] == 0 && Math.abs(demand.trips[1][2] - 200) < 1e-9);

        // Test 3: Everyone who leaves comes back, so 300 commuters make 600 trips
        result.recordNewTask(Math.abs(demand.getTotalTrips() - 600) < 1e-9);

        // Test 4: The transit share scales demand
        result.recordNewTask(Math.abs(new CommuteDemand(stations, 0.25).getTotalTrips() - 150) < 1e-9);

        // Test 5: Departure times cover the whole day exactly once
        result.recordNewTask(Math.abs(java.util.Arrays.stream(DEPARTURES_PER_MINUTE).sum() - 1) < 1e-9);

        // Test 6: The city has no residents commuting out, so all its trips are journeys home.
        // The 8:00 am rush out of the suburbs must return from the city around 5:00 pm.
        StationDemand city = demand.forStation(2);
        Random random = new Random(1);
        int morning = 0, evening = 0;
        for (int i = 0; i < 10000; i++) {
            if (city.pickDestination(480, random) != null) morning++;
            if (city.pickDestination(480 + RETURN_DELAY, random) != null) evening++;
        }
        result.recordNewTask(evening == 10000 && morning < 500);

        return result;
    }
}
