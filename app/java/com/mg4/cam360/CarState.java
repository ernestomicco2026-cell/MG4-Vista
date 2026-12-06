package com.mg4.cam360;

/** 0.0.1: ultimi valori letti dal servizio della retromarcia (per anteprima e sentinella, senza un'altra connessione). */
final class CarState {
    static volatile int gear = CarData.NONE;
    static volatile float speed = Float.NaN;

    private CarState() {
    }
}
