package com.parkinglot.strategy;

import com.parkinglot.enums.VehicleType;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * Strategy for computing a parking fee given vehicle type and stay duration.
 * Swappable to support flat-rate, tiered, dynamic-pricing, etc.
 */
public interface FeeStrategy {
    BigDecimal calculate(VehicleType vehicleType, Duration duration);
}
