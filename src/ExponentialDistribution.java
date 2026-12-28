import java.util.Random;

public class ExponentialDistribution extends RandomDistribution {
    private double lambda;
    private Random random;

    public ExponentialDistribution(double lambda, Random random) {
        this.lambda = lambda;
        this.random = random;
    }

    @Override public double sample() {
        return -(1 / lambda) * Math.log(random.nextDouble());
    }
}
