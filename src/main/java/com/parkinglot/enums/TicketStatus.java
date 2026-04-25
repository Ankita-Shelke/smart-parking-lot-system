package com.parkinglot.enums;

public enum TicketStatus {
    ACTIVE,      // vehicle is currently parked
    PAID,        // fee calculated and paid; vehicle has exited
    CANCELLED    // abnormal termination (e.g., lot shutdown)
}
