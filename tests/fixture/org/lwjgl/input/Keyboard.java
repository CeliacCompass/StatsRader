package org.lwjgl.input;

/** Test stand-in for LWJGL's keyboard: tests press and release keys through the down array. */
public class Keyboard {
    public static final boolean[] down = new boolean[256];
    public static boolean isKeyDown(int key) { return key >= 0 && key < down.length && down[key]; }
    public static String getKeyName(int key) { return key == 37 ? "K" : key == 64 ? "F6" : null; }
}
