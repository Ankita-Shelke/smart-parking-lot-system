package com.parkinglot.service;

import com.parkinglot.enums.SpotType;
import com.parkinglot.enums.TicketStatus;
import com.parkinglot.exception.InvalidTicketException;
import com.parkinglot.exception.ParkingFullException;
import com.parkinglot.model.Floor;
import com.parkinglot.model.ParkingSpot;
import com.parkinglot.model.Ticket;
import com.parkinglot.model.Vehicle;
import com.parkinglot.strategy.FeeStrategy;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Facade service for the parking lot.
 *
 * Responsibilities:
 *   - Entry (check-in): allocate a suitable spot, issue a Ticket.
 *   - Exit (check-out): compute fee, release the spot, close the Ticket.
 *   - Real-time availability reporting.
 *
 * Concurrency model:
 *   - Spot allocation is lock-free on the hot path: each Floor maintains a
 *     {@link java.util.concurrent.ConcurrentLinkedDeque} of free spots and each
 *     {@link ParkingSpot} uses CAS via AtomicReference for ownership. So two
 *     concurrent check-ins cannot claim the same spot.
 *   - Ticket lookup/creation uses a ConcurrentHashMap.
 *   - Per-ticket state transition (check-out) is guarded by a per-ticket lock
 *     (the Ticket object's monitor) so double check-out is impossible.
 *   - We also guard against the same license plate double-entering via a
 *     ConcurrentHashMap keyed by license plate; {@code putIfAbsent} is the
 *     single point of truth.
 */
public final class ParkingLot {

    private final String name;
    private final List<Floor> floors;
    private final FeeStrategy feeStrategy;
    private final Clock clock;

    private final ConcurrentMap<String, Ticket> ticketsById = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Ticket> activeByPlate = new ConcurrentHashMap<>();

    public ParkingLot(String name, List<Floor> floors, FeeStrategy feeStrategy) {
        this(name, floors, feeStrategy, Clock.systemUTC());
    }

    /** Package-visible ctor for tests that want to inject a fixed/mutable Clock. */
    public ParkingLot(String name, List<Floor> floors, FeeStrategy feeStrategy, Clock clock) {
        this.name = Objects.requireNonNull(name);
        if (floors == null || floors.isEmpty()) {
            throw new IllegalArgumentException("Parking lot must have at least one floor");
        }
        this.floors = List.copyOf(floors);
        this.feeStrategy = Objects.requireNonNull(feeStrategy);
        this.clock = Objects.requireNonNull(clock);

        // Contract: floor numbers must be 0..N-1 and match their list index.
        // This lets us do O(1) floors.get(spot.getFloorNumber()) lookups on exit.
        for (int i = 0; i < this.floors.size(); i++) {
            if (this.floors.get(i).getFloorNumber() != i) {
                throw new IllegalArgumentException(
                        "Floor at index " + i + " must have floorNumber " + i
                                + " (got " + this.floors.get(i).getFloorNumber() + ")");
            }
        }
    }

    public String getName() { return name; }
    public List<Floor> getFloors() { return floors; }

    // ---------------------------------------------------------------------
    // Check-in
    // ---------------------------------------------------------------------

    /**
     * Park the given vehicle and return a Ticket.
     * @throws ParkingFullException if no compatible spot is free
     * @throws IllegalStateException if the vehicle is already parked
     */
    public Ticket checkIn(Vehicle vehicle) {
        Objects.requireNonNull(vehicle, "vehicle");

        // Capture arrival time BEFORE allocation so a slow/contended allocation
        // doesn't inflate the billed entry time.
        Instant entryTime = Instant.now(clock);

        ParkingSpot spot = allocateSpot(vehicle)
                .orElseThrow(() -> new ParkingFullException(
                        "No available spot for " + vehicle.getType()));

        Ticket ticket = new Ticket(vehicle, spot, entryTime);

        // putIfAbsent is the atomic source of truth for "one active ticket per plate".
        // If another thread already parked the same plate, release the spot and fail.
        Ticket prev = activeByPlate.putIfAbsent(vehicle.getLicensePlate(), ticket);
        if (prev != null) {
            floors.get(spot.getFloorNumber()).release(spot);
            throw new IllegalStateException(
                    "Vehicle already parked: " + vehicle.getLicensePlate());
        }

        ticketsById.put(ticket.getId(), ticket);
        return ticket;
    }

    /**
     * Find a free spot across all floors.
     * Strategy: scan floors from lowest -> highest; on each floor, prefer the
     * smallest SpotType that fits, then fall back to larger ones.
     * Short-circuits on the first successful atomic claim.
     */
    private Optional<ParkingSpot> allocateSpot(Vehicle vehicle) {
        for (Floor floor : floors) {
            Optional<ParkingSpot> spot = floor.tryAllocate(vehicle);
            if (spot.isPresent()) return spot;
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------------
    // Check-out
    // ---------------------------------------------------------------------

    /**
     * Check out a parked vehicle by ticket id. Releases the spot and returns the
     * updated ticket with fee + exit time.
     */
    public Ticket checkOut(String ticketId) {
        Ticket ticket = ticketsById.get(ticketId);
        if (ticket == null) {
            throw new InvalidTicketException("Unknown ticket: " + ticketId);
        }

        // Serialize completion on a per-ticket lock: prevents double check-out
        // but does not block other tickets.
        synchronized (ticket) {
            if (ticket.getStatus() != TicketStatus.ACTIVE) {
                throw new InvalidTicketException(
                        "Ticket is not active: " + ticketId + " (" + ticket.getStatus() + ")");
            }

            Instant exitTime = Instant.now(clock);
            Duration stay = Duration.between(ticket.getEntryTime(), exitTime);
            BigDecimal fee = feeStrategy.calculate(ticket.getVehicle().getType(), stay);

            ticket.complete(exitTime, fee);
        }

        // Clean up indexes AFTER state transition so concurrent readers see a
        // consistent view. Release the spot last so availability reporting is
        // accurate.
        activeByPlate.remove(ticket.getVehicle().getLicensePlate(), ticket);
        floors.get(ticket.getSpot().getFloorNumber()).release(ticket.getSpot());

        return ticket;
    }

    // ---------------------------------------------------------------------
    // Availability / reporting
    // ---------------------------------------------------------------------

    public int totalCapacity() {
        int total = 0;
        for (Floor f : floors) {
            for (SpotType st : SpotType.values()) total += f.totalSpotsOfType(st);
        }
        return total;
    }

    public int availableSpots() {
        int free = 0;
        for (Floor f : floors) {
            for (SpotType st : SpotType.values()) free += f.freeSpotsOfType(st);
        }
        return free;
    }

    public int availableSpots(SpotType type) {
        int free = 0;
        for (Floor f : floors) free += f.freeSpotsOfType(type);
        return free;
    }

    public Optional<Ticket> findActiveTicket(String licensePlate) {
        return Optional.ofNullable(activeByPlate.get(licensePlate));
    }

    public List<Ticket> allTickets() {
        return Collections.unmodifiableList(new ArrayList<>(ticketsById.values()));
    }
}
