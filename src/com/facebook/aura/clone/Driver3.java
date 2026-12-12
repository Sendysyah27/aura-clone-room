package com.facebook.aura.clone;

/** Slot 4 driver — shares process :slot3 with Slot3. */
public class Driver3 extends DriverActivity {
    @Override protected int slotIndex() { return 4; }
}
