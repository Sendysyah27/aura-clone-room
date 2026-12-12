package com.facebook.aura.clone;

/** Slot 2 driver — shares process :slot1 with Slot1. */
public class Driver1 extends DriverActivity {
    @Override protected int slotIndex() { return 2; }
}
