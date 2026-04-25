package com.parkinglot.model;

import com.parkinglot.enums.SpotType;
import com.parkinglot.enums.VehicleType;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A single parking spot on a floor.
 *
 * Thread-safety: occupancy transitions use an {@link AtomicReference} holding the
 * currently-parked Vehicle (or null when free). Callers MUST use
 * {@link #tryOccupy(Vehicle)} / {@link #free()} rather than direct mutation so that
 * only a single thread can claim a spot under contention.
 */
public final class ParkingSpot {
    private final String id;
    private final int floorNumber;
    private final SpotType type;
    private final AtomicReference<Vehicle> occupant = new AtomicReference<>(null);

    public ParkingSpot(String id, int floorNumber, SpotType type) {
        this.id = Objects.requireNonNull(id);
        this.floorNumber = floorNumber;
        this.type = Objects.requireNonNull(type);
    }

    public String getId() {
        return id;
    }

    public int getFloorNumber() {
        return floorNumber;
    }

    public SpotType getType() {
        return type;
    }

    public boolean isFree() {
        return occupant.get() == null;
    }

    public Vehicle getOccupant() {
        return occupant.get();
    }

    /** Returns true if the spot physically fits the vehicle (size check only). */
    public boolean canFit(VehicleType vehicleType) {
        return this.type.getSize() >= vehicleType.getSize();
    }

    /**
     * Atomically tries to claim this spot for the given vehicle.
     * @return true if claim succeeded, false if another thread got here first.
     */
    public boolean tryOccupy(Vehicle vehicle) {
        Objects.requireNonNull(vehicle);
        if (!canFit(vehicle.getType())) return false;
        return occupant.compareAndSet(null, vehicle);
    }

    /** Releases this spot. Idempotent. */
    public void free() {
        occupant.set(null);
    }

    @Override
    public String toString() {
        return "Spot{" + id + ", F" + floorNumber + ", " + type
                + (isFree() ? ", FREE" : ", " + occupant.get().getLicensePlate()) + "}";
    }
}
