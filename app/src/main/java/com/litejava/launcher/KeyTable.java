package com.litejava.launcher;

/** Generated keyboard table: names, X11 keycodes (what LWJGL reads), GLFW codes (what layout files use). */
final class KeyTable {
    static final String[] NAMES = {"Esc", "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12", "Tab", "Enter", "Backspace", "Insert", "Delete", "Right", "Left", "Down", "Up", "PageUp", "PageDown", "Home", "End", "CapsLock", "Space", "Shift", "Ctrl", "Alt", "Shift (يمين)", "Ctrl (يمين)", "Alt (يمين)", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "A", "S", "D", "F", "G", "H", "J", "K", "L", "Z", "X", "C", "V", "B", "N", "M", "-", "=", "[", "]", ";", "'", ",", ".", "/", "\\", "`"};
    static final int[] X11 = {9, 67, 68, 69, 70, 71, 72, 73, 74, 75, 76, 95, 96, 23, 36, 22, 118, 119, 114, 113, 116, 111, 112, 117, 110, 115, 66, 65, 50, 37, 64, 62, 105, 108, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 38, 39, 40, 41, 42, 43, 44, 45, 46, 52, 53, 54, 55, 56, 57, 58, 20, 21, 34, 35, 47, 48, 59, 60, 61, 51, 49};
    static final int[] GLFW = {256, 290, 291, 292, 293, 294, 295, 296, 297, 298, 299, 300, 301, 258, 257, 259, 260, 261, 262, 263, 264, 265, 266, 267, 268, 269, 280, 32, 340, 341, 342, 344, 345, 346, 49, 50, 51, 52, 53, 54, 55, 56, 57, 48, 81, 87, 69, 82, 84, 89, 85, 73, 79, 80, 65, 83, 68, 70, 71, 72, 74, 75, 76, 90, 88, 67, 86, 66, 78, 77, 45, 61, 91, 93, 59, 39, 44, 46, 47, 92, 96};

    static int indexOfX11(int code) { for (int i = 0; i < X11.length; i++) if (X11[i] == code) return i; return -1; }
    static int indexOfGlfw(int code) { for (int i = 0; i < GLFW.length; i++) if (GLFW[i] == code) return i; return -1; }
}
