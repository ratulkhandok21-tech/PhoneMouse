package com.phonemouse;

/** Something that can deliver mouse actions to the PC. */
public interface MouseSender {
    int LEFT = 0;
    int RIGHT = 1;
    int MIDDLE = 2;

    /** Status updates for the UI. Always delivered on the main thread. */
    interface StatusListener {
        void onStatus(String message, boolean connected);
    }

    void start();

    void stop();

    boolean isConnected();

    /** Relative pointer move in pixels-ish units. */
    void move(int dx, int dy);

    /** Press or release a button (LEFT / RIGHT / MIDDLE). */
    void button(int button, boolean down);

    /** Wheel notches. Positive = scroll up, negative = scroll down. */
    void scroll(int notches);
}
