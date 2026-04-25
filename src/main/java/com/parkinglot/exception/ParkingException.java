package com.parkinglot.exception;

/** Base runtime exception for all parking-lot domain errors. */
public class ParkingException extends RuntimeException {
    public ParkingException(String message) {
        super(message);
    }
}
