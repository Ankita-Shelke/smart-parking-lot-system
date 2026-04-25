package com.parkinglot.exception;

/** Thrown when a ticket is unknown, already paid, or otherwise unusable. */
public class InvalidTicketException extends ParkingException {
    public InvalidTicketException(String message) {
        super(message);
    }
}
