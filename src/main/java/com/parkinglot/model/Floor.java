package com.parkinglot.model;

import com.parkinglot.enums.SpotType;
import com.parkinglot.enums.VehicleType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * One floor in the parking lot.
 *
 * Spots are partitioned by {@link SpotType}, and each partition keeps a
 * lock-free pool of currently-free spots in a {@link ConcurrentLinkedDeque}.
 * Allocation polls the pool and atomically claims the spot; freeing returns
 * the spot to the pool. This avoids a lot-wide lock on the hot path.
 */
public final class Floor {
    private final int floorNumber;
    private final Map<SpotType, List<ParkingSpot>> allSpotsByType = new EnumMap<>(SpotType.class);
    private final Map<SpotType, ConcurrentLinkedDeque<ParkingSpot>> freePools = new EnumMap<>(SpotType.class);

    public Floor(int floorNumber) {
        this.floorNumber = floorNumber;
        for (SpotType t : SpotType.values()) {
            allSpotsByType.put(t, new ArrayList<>());
            freePools.put(t, new ConcurrentLinkedDeque<>());
        }
    }

    public int getFloorNumber() {
        return floorNumber;
    }

    public void addSpot(ParkingSpot spot) {
        if (spot.getFloorNumber() != floorNumber) {
            throw new IllegalArgumentException("Spot floor mismatch");
        }
        allSpotsByType.get(spot.getType()).add(spot);
        freePools.get(spot.getType()).add(spot);
    }

    /**
     * Try to find and atomically claim a free spot on this floor for the vehicle,
     * preferring the smallest compatible SpotType first.
     */
    public Optional<ParkingSpot> tryAllocate(Vehicle vehicle) {
        VehicleType vt = vehicle.getType();
        // Try smallest-fitting type first, then larger ones as fallback.
        for (SpotType st : SpotType.values()) {
            if (st.getSize() < vt.getSize()) continue;
            ConcurrentLinkedDeque<ParkingSpot> pool = freePools.get(st);
            // Poll until we either claim one or pool is empty.
            // Spots we couldn't claim (lost CAS) are discarded — freeing re-adds them.
            while (true) {
                ParkingSpot candidate = pool.pollFirst();
                if (candidate == null) break;
                if (candidate.tryOccupy(vehicle)) {
                    return Optional.of(candidate);
                }
                // Lost CAS: drop it. free() will re-add when the winning thread releases.
            }
        }
        return Optional.empty();
    }

    /** Return a spot to its free pool (called on vehicle exit). */
    public void release(ParkingSpot spot) {
        spot.free();
        freePools.get(spot.getType()).addLast(spot);
    }

    public int totalSpotsOfType(SpotType type) {
        return allSpotsByType.get(type).size();
    }

    public int freeSpotsOfType(SpotType type) {
        // size() on ConcurrentLinkedDeque is O(n) but only used for reporting.
        int free = 0;
        for (ParkingSpot s : allSpotsByType.get(type)) if (s.isFree()) free++;
        return free;
    }

    public List<ParkingSpot> getSpots(SpotType type) {
        return Collections.unmodifiableList(allSpotsByType.get(type));
    }
}
