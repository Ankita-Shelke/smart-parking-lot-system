package com.parkinglot.exception;

/** Thrown when the lot has no suitable spot for the incoming vehicle. */
public class ParkingFullException extends ParkingException {
    public ParkingFullException(String message) {
        super(message);
    }
}
