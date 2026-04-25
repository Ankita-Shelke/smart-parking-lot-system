package com.parkinglot.strategy;

import com.parkinglot.enums.VehicleType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Hourly-rate fee strategy.
 *
 * Formula: fee = baseFee + hourlyRate * ceil(durationHours)
 *  - Any partial hour rounds up to a full hour (standard parking-lot billing).
 *  - {@code baseFee} covers the first entry cost (can be 0).
 *
 * Rates are configurable per vehicle type.
 */
public final class HourlyRateFeeStrategy implements FeeStrategy {

    private final BigDecimal baseFee;
    private final Map<VehicleType, BigDecimal> hourlyRates;

    public HourlyRateFeeStrategy(BigDecimal baseFee, Map<VehicleType, BigDecimal> hourlyRates) {
        this.baseFee = Objects.requireNonNull(baseFee);
        this.hourlyRates = new EnumMap<>(Objects.requireNonNull(hourlyRates));
        for (VehicleType t : VehicleType.values()) {
            if (!this.hourlyRates.containsKey(t)) {
                throw new IllegalArgumentException("Missing rate for " + t);
            }
        }
    }

    /** Sensible default rates for demo use. */
    public static HourlyRateFeeStrategy defaultRates() {
        Map<VehicleType, BigDecimal> rates = new EnumMap<>(VehicleType.class);
        rates.put(VehicleType.MOTORCYCLE, new BigDecimal("10.00"));
        rates.put(VehicleType.CAR,        new BigDecimal("20.00"));
        rates.put(VehicleType.BUS,        new BigDecimal("50.00"));
        return new HourlyRateFeeStrategy(new BigDecimal("5.00"), rates);
    }

    @Override
    public BigDecimal calculate(VehicleType vehicleType, Duration duration) {
        Objects.requireNonNull(vehicleType);
        Objects.requireNonNull(duration);
        if (duration.isNegative()) {
            throw new IllegalArgumentException("Duration cannot be negative");
        }
        long seconds = duration.getSeconds();
        // ceil(seconds / 3600), minimum 1 hour billed.
        long billedHours = Math.max(1, (seconds + 3599) / 3600);
        BigDecimal rate = hourlyRates.get(vehicleType);
        return baseFee.add(rate.multiply(BigDecimal.valueOf(billedHours)))
                      .setScale(2, RoundingMode.HALF_UP);
    }
}
