package com.phonemouse;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Move the cursor by moving the phone in the air.
 *
 * Gyroscope mode (most phones): turn the phone left/right to move the cursor
 * left/right, tilt the top up/down to move it up/down. The gravity sensor is
 * used to find "up", so turning left/right works the same whether the phone
 * is held flat like a TV remote or upright.
 *
 * Tilt mode (phones without a gyroscope): the accelerometer works like a
 * joystick. The way the phone is held when Air mouse is switched on is the
 * "rest" position; tilting away from it moves the cursor in that direction.
 */
public class AirMouse implements SensorEventListener {

    public interface Callbacks {
        void onMove(int dx, int dy);
    }

    // Gyroscope tuning
    private static final float GYRO_PIXELS_PER_RADIAN = 900f;
    private static final float GYRO_DEADZONE = 0.025f;     // rad/s, hides hand tremor and drift
    // Tilt tuning
    private static final float TILT_DEADZONE = 0.9f;       // m/s^2 (~5 degrees)
    private static final float TILT_PIXELS_PER_SEC = 140f; // per m/s^2 beyond the deadzone

    private final SensorManager sm;
    private final Sensor gyro, gravity, accel;
    private final Callbacks callbacks;

    private boolean running;
    private float sensitivity = 1.5f;

    // Current "up" direction in phone coordinates (unit vector).
    private float upX = 0, upY = 0, upZ = 1;
    private boolean haveUp;
    // Tilt mode rest position.
    private float restX, restY;
    private boolean haveRest;

    private long lastTs;
    private float smoothX, smoothY, remX, remY;

    public AirMouse(Context context, Callbacks callbacks) {
        this.callbacks = callbacks;
        sm = context.getSystemService(SensorManager.class);
        gyro = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        gravity = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
        accel = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    public boolean isAvailable() {
        return gyro != null || accel != null;
    }

    public boolean usesGyro() {
        return gyro != null;
    }

    public void setSensitivity(float s) {
        sensitivity = s;
    }

    public boolean isRunning() {
        return running;
    }

    public void start() {
        if (running || sm == null || !isAvailable()) return;
        running = true;
        lastTs = 0;
        smoothX = smoothY = remX = remY = 0;
        haveUp = false;
        haveRest = false;
        int rate = 10_000; // 100 Hz
        if (gyro != null) {
            sm.registerListener(this, gyro, rate);
            if (gravity != null) sm.registerListener(this, gravity, rate);
            else if (accel != null) sm.registerListener(this, accel, rate);
        } else {
            sm.registerListener(this, accel, rate);
        }
    }

    public void stop() {
        if (!running) return;
        running = false;
        if (sm != null) sm.unregisterListener(this);
    }

    /** Make the current hold position the new rest position (tilt mode). */
    public void recenter() {
        haveRest = false;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (gyro != null) {
            if (type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_ACCELEROMETER) {
                updateUp(e.values);
            } else if (type == Sensor.TYPE_GYROSCOPE) {
                onGyro(e);
            }
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            onTilt(e);
        }
    }

    private void updateUp(float[] v) {
        float n = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (n < 1f) return;
        float x = v[0] / n, y = v[1] / n, z = v[2] / n;
        if (!haveUp) {
            upX = x; upY = y; upZ = z;
            haveUp = true;
        } else { // light smoothing (raw accelerometer is noisy)
            upX += 0.2f * (x - upX);
            upY += 0.2f * (y - upY);
            upZ += 0.2f * (z - upZ);
        }
    }

    private void onGyro(SensorEvent e) {
        float dt = deltaSeconds(e.timestamp);
        if (dt <= 0) return;
        float wx = e.values[0], wy = e.values[1], wz = e.values[2];

        // Yaw = rotation around the real-world vertical axis (turning left/right).
        float yaw = wx * upX + wy * upY + wz * upZ;
        // Pitch = tilting the top of the phone up/down (rotation around the phone's X axis).
        float pitch = wx;

        yaw = deadzone(yaw, GYRO_DEADZONE);
        pitch = deadzone(pitch, GYRO_DEADZONE);

        float k = GYRO_PIXELS_PER_RADIAN * sensitivity * dt;
        emit(-yaw * k, -pitch * k);
    }

    private void onTilt(SensorEvent e) {
        float dt = deltaSeconds(e.timestamp);
        float ax = e.values[0], ay = e.values[1];
        if (!haveRest) {
            restX = ax;
            restY = ay;
            haveRest = true;
            return;
        }
        if (dt <= 0) return;
        // Right edge down -> x goes negative -> cursor right. Top up -> y grows -> cursor up.
        float tx = deadzone(restX - ax, TILT_DEADZONE);
        float ty = deadzone(restY - ay, TILT_DEADZONE);
        float k = TILT_PIXELS_PER_SEC * sensitivity * dt;
        emit(tx * k, ty * k);
    }

    private void emit(float dx, float dy) {
        // Gentle smoothing so the cursor doesn't shake.
        smoothX += 0.5f * (dx - smoothX);
        smoothY += 0.5f * (dy - smoothY);
        remX += smoothX;
        remY += smoothY;
        int ix = (int) remX, iy = (int) remY;
        remX -= ix;
        remY -= iy;
        if (ix != 0 || iy != 0) callbacks.onMove(ix, iy);
    }

    private float deltaSeconds(long ts) {
        if (lastTs == 0) {
            lastTs = ts;
            return 0;
        }
        float dt = (ts - lastTs) / 1e9f;
        lastTs = ts;
        return Math.min(dt, 0.05f); // ignore long gaps
    }

    private static float deadzone(float v, float dz) {
        if (Math.abs(v) < dz) return 0;
        return v > 0 ? v - dz : v + dz;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
