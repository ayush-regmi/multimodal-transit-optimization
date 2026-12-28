public class CityInfoHolder {
    private String name;
    private double distanceFromOrigin;

    public String getName() { return name; }
    public double getDistanceFromOrigin() { return distanceFromOrigin; }

    public CityInfoHolder(String name, double distanceFromOrigin) {
        this.name = name;
        this.distanceFromOrigin = distanceFromOrigin;
    }
}
