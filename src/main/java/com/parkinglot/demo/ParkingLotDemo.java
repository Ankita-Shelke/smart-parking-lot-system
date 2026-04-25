package com.parkinglot.demo;

import com.parkinglot.enums.SpotType;
import com.parkinglot.enums.VehicleType;
import com.parkinglot.exception.ParkingFullException;
import com.parkinglot.model.Floor;
import com.parkinglot.model.ParkingSpot;
import com.parkinglot.model.Ticket;
import com.parkinglot.model.Vehicle;
import com.parkinglot.service.ParkingLot;
import com.parkinglot.strategy.HourlyRateFeeStrategy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demonstration of the Smart Parking Lot domain model.
 *
 * Scenario 1: Basic check-in / check-out with a mutable clock to show fee calc.
 * Scenario 2: Concurrent entries to prove spot allocation is race-free.
 */
public final class ParkingLotDemo {

    public static void main(String[] args) throws Exception {
        System.out.println("==== SCENARIO 1: Basic check-in / check-out with fee ====");
        scenarioBasicLifecycle();

        System.out.println();
        System.out.println("==== SCENARIO 2: Concurrent check-ins ====");
        scenarioConcurrentCheckIns();
    }

    // ------------------------------------------------------------------
    // Scenario 1
    // ------------------------------------------------------------------
    private static void scenarioBasicLifecycle() {
        MutableClock clock = new MutableClock(Instant.parse("2025-01-15T09:00:00Z"));

        ParkingLot lot = new ParkingLot(
                "Downtown Lot",
                buildFloors(/* floors */ 2, /* mcPerFloor */ 2, /* carPerFloor */ 3, /* busPerFloor */ 1),
                HourlyRateFeeStrategy.defaultRates(),
                clock
        );

        System.out.println("Total capacity : " + lot.totalCapacity());
        System.out.println("Available (all): " + lot.availableSpots());
        System.out.println("Available (CAR): " + lot.availableSpots(SpotType.COMPACT));

        Vehicle car = new Vehicle("KA-01-AB-1234", VehicleType.CAR);
        Ticket t1 = lot.checkIn(car);
        System.out.println("Checked in     : " + t1);
        System.out.println("Available (all): " + lot.availableSpots());

        // Advance the clock by 2h 15m -> should bill 3 hours (ceiling).
        clock.advance(Duration.ofHours(2).plusMinutes(15));
        Ticket closed = lot.checkOut(t1.getId());
        Duration stay = Duration.between(closed.getEntryTime(), closed.getExitTime());
        System.out.println("Checked out    : " + closed);
        System.out.println("Stay duration  : " + stay.toMinutes() + " min");
        System.out.println("Fee charged    : $" + closed.getFee()
                + "  (base 5.00 + 3h * 20.00 = 65.00 expected)");

        // Motorcycle should prefer MOTORCYCLE spots over larger ones.
        Vehicle bike = new Vehicle("KA-05-ZZ-9999", VehicleType.MOTORCYCLE);
        Ticket t2 = lot.checkIn(bike);
        System.out.println("Bike checked in: " + t2 + "  (spot type="
                + t2.getSpot().getType() + ")");

        // Try to fill all bus spots and verify ParkingFullException.
        int busCapacity = lot.availableSpots(SpotType.LARGE);
        for (int i = 0; i < busCapacity; i++) {
            lot.checkIn(new Vehicle("BUS-" + i, VehicleType.BUS));
        }
        try {
            lot.checkIn(new Vehicle("BUS-OVERFLOW", VehicleType.BUS));
            System.out.println("ERROR: overflow bus should have been rejected");
        } catch (ParkingFullException e) {
            System.out.println("Overflow bus   : correctly rejected -> " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Scenario 2: concurrency
    // ------------------------------------------------------------------
    private static void scenarioConcurrentCheckIns() throws Exception {
        // 10 car spots, 50 cars trying to enter simultaneously.
        // Exactly 10 should succeed, 40 should get ParkingFullException,
        // and no two successful tickets should share a spot.
        ParkingLot lot = new ParkingLot(
                "Stress Lot",
                buildFloors(1, 0, 10, 0),
                HourlyRateFeeStrategy.defaultRates()
        );

        int attempts = 50;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(attempts);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger rejections = new AtomicInteger();
        ConcurrentLinkedQueue<Ticket> granted = new ConcurrentLinkedQueue<>();

        for (int i = 0; i < attempts; i++) {
            final int id = i;
            pool.submit(() -> {
                try {
                    start.await();
                    Ticket t = lot.checkIn(new Vehicle("CAR-" + id, VehicleType.CAR));
                    granted.add(t);
                    successes.incrementAndGet();
                } catch (ParkingFullException e) {
                    rejections.incrementAndGet();
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        // Check no two tickets claim the same spot.
        long distinctSpots = granted.stream().map(t -> t.getSpot().getId()).distinct().count();

        System.out.println("Attempts       : " + attempts);
        System.out.println("Granted        : " + successes.get());
        System.out.println("Rejected (full): " + rejections.get());
        System.out.println("Distinct spots : " + distinctSpots
                + (distinctSpots == successes.get() ? "  (OK, no double-booking)" : "  FAIL"));
        System.out.println("Free after     : " + lot.availableSpots(SpotType.COMPACT));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Build N floors each with the specified spot counts per type. */
    private static List<Floor> buildFloors(int floorCount, int mc, int car, int bus) {
        List<Floor> floors = new ArrayList<>();
        for (int f = 0; f < floorCount; f++) {
            Floor floor = new Floor(f);
            for (int i = 0; i < mc; i++)
                floor.addSpot(new ParkingSpot("F" + f + "-M" + i, f, SpotType.MOTORCYCLE));
            for (int i = 0; i < car; i++)
                floor.addSpot(new ParkingSpot("F" + f + "-C" + i, f, SpotType.COMPACT));
            for (int i = 0; i < bus; i++)
                floor.addSpot(new ParkingSpot("F" + f + "-L" + i, f, SpotType.LARGE));
            floors.add(floor);
        }
        return floors;
    }

    /** A tiny mutable Clock for demos — production code should use a real Clock. */
    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant start) { this.now = start; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public Instant instant() { return now; }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    }
}
