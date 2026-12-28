public class SimulationConfig {
    protected int numTrains;
    protected int trainCapacity;
    protected int trainSpeed;
    protected int numBusses;
    protected int busCapacity;
    protected int busSpeed;
    protected double transitShare;
    protected long seed;

    /** Speeds are in km/h. Runs with the same seed see exactly the same passengers. */
    public SimulationConfig (int numTrains, int trainCapacity, int trainSpeed, int numBusses, int busCapacity, int busSpeed, long seed) {
        this(numTrains, trainCapacity, trainSpeed, numBusses, busCapacity, busSpeed, 1.0, seed);
    }

    /** @param transitShare Share of commuters who use this system (1.0 = all of them) */
    public SimulationConfig (int numTrains, int trainCapacity, int trainSpeed, int numBusses, int busCapacity, int busSpeed, double transitShare, long seed) {
        this.numTrains = numTrains;
        this.trainCapacity = trainCapacity;
        this.trainSpeed = trainSpeed;
        this.numBusses = numBusses;
        this.busCapacity = busCapacity;
        this.busSpeed = busSpeed;
        this.transitShare = transitShare;
        this.seed = seed;
    }
}
