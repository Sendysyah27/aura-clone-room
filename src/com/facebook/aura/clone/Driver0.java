package com.facebook.aura.clone;

/** Slot 1 driver — shares process :slot0 with Slot0. */
public class Driver0 extends DriverActivity {
    @Override protected int slotIndex() { return 1; }
}
