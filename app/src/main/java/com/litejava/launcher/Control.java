package com.litejava.launcher;

/** One on-screen control. Position is a fraction (0..1) of the free area, so it adapts to any screen. */
final class Control {
    static final int TYPE_KEY = 0;
    static final int TYPE_JOYSTICK = 1;
    static final int TYPE_MOUSE_LEFT = 2;
    static final int TYPE_MOUSE_RIGHT = 3;

    String id;
    String name;
    int type;
    int x11;          // X11 keycode sent to the game (keys only)
    boolean toggle;   // press once to hold, press again to release
    boolean dragAim;  // move the aim while this mouse button is held
    float xFrac;
    float yFrac;
    int sizeDp;
    int widthDp;
    int heightDp;
    float opacity = 1.0f;
    boolean circular;

    Control(String id, String name, int type, int x11, boolean toggle, float xFrac, float yFrac, int sizeDp) {
        this(id, name, type, x11, toggle, xFrac, yFrac, sizeDp, 1.0f);
    }

    Control(String id, String name, int type, int x11, boolean toggle, float xFrac, float yFrac, int sizeDp, float opacity) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.x11 = x11;
        this.toggle = toggle;
        this.xFrac = xFrac;
        this.yFrac = yFrac;
        this.sizeDp = sizeDp;
        this.widthDp = sizeDp;
        this.heightDp = sizeDp;
        this.opacity = Math.max(0.10f, Math.min(1.0f, opacity));
        this.circular = sizeDp >= 60;
    }

    Control copy() {
        Control copy = new Control(id, name, type, x11, toggle, xFrac, yFrac, sizeDp, opacity);
        copy.circular = circular;
        copy.dragAim = dragAim;
        copy.widthDp = widthDp;
        copy.heightDp = heightDp;
        return copy;
    }
}
