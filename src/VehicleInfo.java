public class VehicleInfo {
    private int vehicleCapacity; //number of people that can fit on a vehicle
    private int numVehicles; //number of vehicles available for tasks
    private int vehicleSpeed; //average road speed in kmh

    public int getVehicleCapacity() { return vehicleCapacity; }
    public int getVehicleSpeed() { return vehicleSpeed; }
    public int getNumVehicles() { return numVehicles; }
    public VehicleInfo(int capacity, int count, int speed) {
        vehicleCapacity = capacity;
        numVehicles = count;
        vehicleSpeed = speed;
    }
}
