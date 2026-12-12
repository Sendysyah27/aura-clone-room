package com.facebook.aura.clone;

/** Slot 3 driver — shares process :slot2 with Slot2. */
public class Driver2 extends DriverActivity {
    @Override protected int slotIndex() { return 3; }
}
