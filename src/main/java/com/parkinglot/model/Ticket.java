package com.parkinglot.model;

import com.parkinglot.enums.TicketStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A parking transaction. Created at check-in, completed at check-out.
 *
 * Mutation of status/exitTime/fee is only done by ParkingLot under a per-ticket
 * synchronized block, so no volatile/atomic fields are needed here.
 */
public final class Ticket {
    private final String id;
    private final Vehicle vehicle;
    private final ParkingSpot spot;
    private final Instant entryTime;

    private Instant exitTime;
    private BigDecimal fee;
    private TicketStatus status;

    public Ticket(Vehicle vehicle, ParkingSpot spot, Instant entryTime) {
        this.id = UUID.randomUUID().toString();
        this.vehicle = Objects.requireNonNull(vehicle);
        this.spot = Objects.requireNonNull(spot);
        this.entryTime = Objects.requireNonNull(entryTime);
        this.status = TicketStatus.ACTIVE;
    }

    public String getId() { return id; }
    public Vehicle getVehicle() { return vehicle; }
    public ParkingSpot getSpot() { return spot; }
    public Instant getEntryTime() { return entryTime; }
    public Instant getExitTime() { return exitTime; }
    public BigDecimal getFee() { return fee; }
    public TicketStatus getStatus() { return status; }

    /** Called by ParkingLot on successful check-out. */
    public void complete(Instant exitTime, BigDecimal fee) {
        this.exitTime = exitTime;
        this.fee = fee;
        this.status = TicketStatus.PAID;
    }

    /** Called by ParkingLot for abnormal termination. */
    public void cancel() {
        this.status = TicketStatus.CANCELLED;
    }

    @Override
    public String toString() {
        return "Ticket{" + id.substring(0, 8) + ", " + vehicle.getLicensePlate()
                + " @ " + spot.getId() + ", " + status
                + (fee != null ? ", fee=" + fee : "") + "}";
    }
}
