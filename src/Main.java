import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs the fleet experiment: every combination of trains and buses, for two demand cases,
 * repeated with several random seeds. Writes one row per run to csv/results.csv.
 *
 * Usage: java Main [station file]
 */
public class Main {
    // Demand cases: about today's share of commuters using transit, and every commuter
    private static final double[] TRANSIT_SHARES = { 0.22, 1.0 };

    // Every fleet is tested on the same seeds, so fleets are compared on identical passengers
    private static final int SEEDS = 5;

    private static final int MIN_TRAINS = 4, MAX_TRAINS = 80, TRAIN_STEP = 1;
    private static final int MIN_BUSES = 20, MAX_BUSES = 400, BUS_STEP = 10;

    private static final int TRAIN_CAPACITY = 1000;
    private static final int TRAIN_SPEED = 80; // km/h between stops
    private static final int BUS_CAPACITY = 50;
    private static final int BUS_SPEED = 20;   // km/h between stops

    private static final double DURATION = 1680.0; // Minutes: one day of passengers plus 4 hours to finish trips

    private static final String RESULTS_FILE = "csv/results.csv";

    private record Run(SimulationConfig config, Future<OutputDataConfig> result) {}

    public static void main(String[] args) {
        String stationFile = args.length > 0 ? args[0] : new File("csv", "stations.csv").getPath();

        int threads = Runtime.getRuntime().availableProcessors();
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Run> runs = new ArrayList<>();

        for (double share : TRANSIT_SHARES) {
            for (int trains = MIN_TRAINS; trains <= MAX_TRAINS; trains += TRAIN_STEP) {
                for (int buses = MIN_BUSES; buses <= MAX_BUSES; buses += BUS_STEP) {
                    for (int seed = 1; seed <= SEEDS; seed++) {
                        SimulationConfig config = new SimulationConfig(trains, TRAIN_CAPACITY, TRAIN_SPEED,
                                buses, BUS_CAPACITY, BUS_SPEED, share, seed);
                        runs.add(new Run(config, executor.submit(() -> new Simulation(stationFile, config).run(DURATION))));
                    }
                }
            }
        }
        System.out.printf("Running %,d simulations on %d threads%n", runs.size(), threads);

        try {
            writeResults(runs);
        } catch (InterruptedException | ExecutionException | IOException e) {
            // An incomplete experiment must not look like a finished one
            executor.shutdownNow();
            System.err.println("Experiment failed, no results written: " + e);
            System.exit(1);
        }
        executor.shutdown();
        System.out.println("Results saved to " + RESULTS_FILE);
    }

    private static void writeResults(List<Run> runs) throws InterruptedException, ExecutionException, IOException {
        List<String> lines = new ArrayList<>();
        lines.add("TransitShare,Trains,Buses,Seed,AvgServiceTime,LongestServiceTime,CompletedJobs,GeneratedJobs");
        for (Run run : runs) {
            OutputDataConfig result = run.result().get();
            lines.add(String.format(Locale.ROOT, "%.2f,%d,%d,%d,%.3f,%.2f,%d,%d",
                    run.config().transitShare, result.numTrains, result.numBuses, run.config().seed,
                    result.avgServiceTime, result.longestServiceTime,
                    result.totalCompletedJobs, result.totalGeneratedJobs));
            int done = lines.size() - 1;
            if (done % (runs.size() / 10) == 0) System.out.printf("%d%% done%n", 100L * done / runs.size());
        }

        File file = new File(RESULTS_FILE);
        file.getAbsoluteFile().getParentFile().mkdirs();
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file))) {
            for (String line : lines) {
                writer.write(line);
                writer.newLine();
            }
        }
    }
}
