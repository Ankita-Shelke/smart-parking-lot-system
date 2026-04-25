package com.parkinglot.enums;

/**
 * Parking spot sizes ordered from smallest -> largest.
 * A vehicle of type X fits in a spot whose size >= X.
 */
public enum SpotType {
    MOTORCYCLE(0),
    COMPACT(1),   // fits CAR
    LARGE(2);     // fits BUS

    private final int size;

    SpotType(int size) {
        this.size = size;
    }

    public int getSize() {
        return size;
    }

    /**
     * Returns the smallest SpotType that can hold the given vehicle type.
     */
    public static SpotType smallestFor(VehicleType vehicleType) {
        return switch (vehicleType) {
            case MOTORCYCLE -> MOTORCYCLE;
            case CAR -> COMPACT;
            case BUS -> LARGE;
        };
    }
}
