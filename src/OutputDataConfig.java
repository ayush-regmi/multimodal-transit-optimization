public class OutputDataConfig {
    public final int numTrains;
    public final int numBuses;
    public final double avgServiceTime;
    public final double longestServiceTime;
    public final int totalCompletedJobs;
    public final long totalGeneratedJobs;

    public OutputDataConfig(int numTrains, int numBuses, double avgTravelTime, double maxTravelTime, int totalCompleteJobs, long totalGeneratedJobs) {
        this.numTrains = numTrains;
        this.numBuses = numBuses;
        this.avgServiceTime = avgTravelTime;
        this.longestServiceTime = maxTravelTime;
        this.totalCompletedJobs = totalCompleteJobs;
        this.totalGeneratedJobs = totalGeneratedJobs;
    }
}
