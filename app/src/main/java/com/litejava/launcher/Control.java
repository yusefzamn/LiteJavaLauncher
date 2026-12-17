package com.litejava.launcher;

/** One on-screen control. Position is a fraction (0..1) of the free area, so it adapts to any screen. */
final class Control {
    static final int TYPE_KEY = 0;
    static final int TYPE_JOYSTICK = 1;

    String id;
    String name;
    int type;
    int x11;          // X11 keycode sent to the game (keys only)
    boolean toggle;   // "شافعي": press once to hold, press again to release
    float xFrac;
    float yFrac;
    int sizeDp;

    Control(String id, String name, int type, int x11, boolean toggle, float xFrac, float yFrac, int sizeDp) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.x11 = x11;
        this.toggle = toggle;
        this.xFrac = xFrac;
        this.yFrac = yFrac;
        this.sizeDp = sizeDp;
    }

    Control copy() {
        return new Control(id, name, type, x11, toggle, xFrac, yFrac, sizeDp);
    }
}
