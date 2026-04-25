package com.parkinglot.enums;

/**
 * Vehicle types ordered by size (smallest -> largest).
 * The ordinal is used for "fit-in-larger-spot" allocation fallback.
 */
public enum VehicleType {
    MOTORCYCLE(0),
    CAR(1),
    BUS(2);

    private final int size;

    VehicleType(int size) {
        this.size = size;
    }

    public int getSize() {
        return size;
    }
}
