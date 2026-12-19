package com.phonemouse;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppQosSettings;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Makes the phone a real Bluetooth HID mouse (Android 9+).
 * Windows sees it as a normal Bluetooth mouse: no software needed on the PC.
 */
@SuppressLint("MissingPermission") // permissions are checked in MainActivity before start()
public class BluetoothMouse implements MouseSender {

    private static final byte REPORT_ID = 1;

    /** Standard 3-button mouse with wheel. Report: [buttons, dx, dy, wheel]. */
    private static final byte[] DESCRIPTOR = new byte[]{
            (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
            (byte) 0x09, (byte) 0x02,       // Usage (Mouse)
            (byte) 0xA1, (byte) 0x01,       // Collection (Application)
            (byte) 0x85, REPORT_ID,         //   Report ID (1)
            (byte) 0x09, (byte) 0x01,       //   Usage (Pointer)
            (byte) 0xA1, (byte) 0x00,       //   Collection (Physical)
            (byte) 0x05, (byte) 0x09,       //     Usage Page (Buttons)
            (byte) 0x19, (byte) 0x01,       //     Usage Minimum (1)
            (byte) 0x29, (byte) 0x03,       //     Usage Maximum (3)
            (byte) 0x15, (byte) 0x00,       //     Logical Minimum (0)
            (byte) 0x25, (byte) 0x01,       //     Logical Maximum (1)
            (byte) 0x95, (byte) 0x03,       //     Report Count (3)
            (byte) 0x75, (byte) 0x01,       //     Report Size (1)
            (byte) 0x81, (byte) 0x02,       //     Input (Data, Variable, Absolute)
            (byte) 0x95, (byte) 0x01,       //     Report Count (1)
            (byte) 0x75, (byte) 0x05,       //     Report Size (5)
            (byte) 0x81, (byte) 0x03,       //     Input (Constant) padding
            (byte) 0x05, (byte) 0x01,       //     Usage Page (Generic Desktop)
            (byte) 0x09, (byte) 0x30,       //     Usage (X)
            (byte) 0x09, (byte) 0x31,       //     Usage (Y)
            (byte) 0x09, (byte) 0x38,       //     Usage (Wheel)
            (byte) 0x15, (byte) 0x81,       //     Logical Minimum (-127)
            (byte) 0x25, (byte) 0x7F,       //     Logical Maximum (127)
            (byte) 0x75, (byte) 0x08,       //     Report Size (8)
            (byte) 0x95, (byte) 0x03,       //     Report Count (3)
            (byte) 0x81, (byte) 0x06,       //     Input (Data, Variable, Relative)
            (byte) 0xC0,                    //   End Collection
            (byte) 0xC0                     // End Collection
    };

    private final Context context;
    private final StatusListener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    // Shared executor for Bluetooth callbacks; never shut down so late callbacks are safe.
    private static final ExecutorService callbackExec = Executors.newSingleThreadExecutor();
    private volatile boolean stopped;

    private BluetoothAdapter adapter;
    private volatile BluetoothHidDevice hid;
    private volatile BluetoothDevice host;
    private volatile boolean registered;
    private int buttons = 0; // only touched on exec thread

    public BluetoothMouse(Context context, StatusListener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void start() {
        BluetoothManager bm = context.getSystemService(BluetoothManager.class);
        adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            status("This phone has no Bluetooth.", false);
            return;
        }
        if (!adapter.isEnabled()) {
            status("Bluetooth is off. Turn it on and choose Bluetooth mode again.", false);
            return;
        }
        status("Starting Bluetooth mouse...", false);
        boolean ok;
        try {
            ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE);
        } catch (SecurityException e) {
            ok = false;
        }
        if (!ok) {
            status("This phone does not allow Bluetooth mouse mode (HID device). "
                    + "Use USB cable / Wi-Fi mode instead.", false);
        }
    }

    @Override
    public void stop() {
        stopped = true;
        BluetoothHidDevice h = hid;
        if (h != null) {
            try {
                BluetoothDevice d = host;
                if (d != null) h.disconnect(d);
                h.unregisterApp();
            } catch (SecurityException ignored) {
            }
            try {
                if (adapter != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, h);
            } catch (Exception ignored) {
            }
        }
        hid = null;
        host = null;
        registered = false;
        exec.shutdown();
    }

    @Override
    public boolean isConnected() {
        return host != null;
    }

    public boolean isRegistered() {
        return registered;
    }

    /** Devices this phone is already paired with (to pick the PC from). */
    public List<BluetoothDevice> bondedDevices() {
        List<BluetoothDevice> list = new ArrayList<>();
        try {
            if (adapter != null) {
                Set<BluetoothDevice> set = adapter.getBondedDevices();
                if (set != null) list.addAll(set);
            }
        } catch (SecurityException ignored) {
        }
        return list;
    }

    public void connectTo(BluetoothDevice device) {
        BluetoothHidDevice h = hid;
        if (h == null || !registered) {
            status("Bluetooth mouse is not ready yet. Wait a moment and try again.", false);
            return;
        }
        status("Connecting to " + name(device) + "...", false);
        try {
            if (!h.connect(device)) {
                status("Could not start connection. On Windows: remove this phone from "
                        + "Bluetooth devices, then pair again.", false);
            }
        } catch (SecurityException e) {
            status("Bluetooth permission missing.", false);
        }
    }

    // ---------------------------------------------------------------- HID setup

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            hid = (BluetoothHidDevice) proxy;
            register();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            hid = null;
            host = null;
            registered = false;
            status("Bluetooth HID service stopped.", false);
        }
    };

    private void register() {
        BluetoothHidDevice h = hid;
        if (h == null) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "Phone Mouse", "Android phone as a mouse", "PhoneMouse",
                BluetoothHidDevice.SUBCLASS1_MOUSE, DESCRIPTOR);
        BluetoothHidDeviceAppQosSettings qos = new BluetoothHidDeviceAppQosSettings(
                BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
                800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX);
        boolean ok;
        try {
            ok = h.registerApp(sdp, null, qos, callbackExec, callback);
        } catch (SecurityException e) {
            ok = false;
        }
        if (!ok) {
            status("Could not register as a Bluetooth mouse. Close other apps that use "
                    + "Bluetooth keyboard/mouse mode, or restart Bluetooth.", false);
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            registered = isRegistered;
            if (!isRegistered) {
                host = null;
                status("Bluetooth mouse stopped.", false);
                return;
            }
            status("Ready. On Windows: Settings > Bluetooth & devices > Add device > Bluetooth, "
                    + "pick this phone. Already paired? Tap 'Connect to PC'.", false);
            // Reconnect to the last host automatically if Android hands it to us.
            BluetoothHidDevice h = hid;
            if (pluggedDevice != null && h != null) {
                try {
                    h.connect(pluggedDevice);
                } catch (SecurityException ignored) {
                }
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                status("Connected to " + name(device) + ". Use the touchpad!", true);
            } else if (state == BluetoothProfile.STATE_CONNECTING) {
                status("Connecting to " + name(device) + "...", false);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (host == null || host.equals(device)) {
                    host = null;
                    status("Disconnected. Tap 'Connect to PC' to reconnect.", false);
                }
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            BluetoothHidDevice h = hid;
            if (h == null) return;
            try {
                h.replyReport(device, type, REPORT_ID, new byte[]{0, 0, 0, 0});
            } catch (SecurityException ignored) {
            }
        }

        @Override
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            BluetoothHidDevice h = hid;
            if (h == null) return;
            try {
                h.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS);
            } catch (SecurityException ignored) {
            }
        }
    };

    // ---------------------------------------------------------------- mouse actions

    @Override
    public void move(int dx, int dy) {
        if (exec.isShutdown()) return;
        exec.execute(() -> {
            int x = dx, y = dy;
            while (x != 0 || y != 0) {
                int sx = clamp(x), sy = clamp(y);
                send(sx, sy, 0);
                x -= sx;
                y -= sy;
            }
        });
    }

    @Override
    public void button(int button, boolean down) {
        if (exec.isShutdown()) return;
        exec.execute(() -> {
            int bit = button == LEFT ? 1 : button == RIGHT ? 2 : 4;
            if (down) buttons |= bit;
            else buttons &= ~bit;
            send(0, 0, 0);
        });
    }

    @Override
    public void scroll(int notches) {
        if (exec.isShutdown()) return;
        exec.execute(() -> {
            int n = notches;
            while (n != 0) {
                int s = clamp(n);
                send(0, 0, s);
                n -= s;
            }
        });
    }

    private void send(int dx, int dy, int wheel) {
        BluetoothHidDevice h = hid;
        BluetoothDevice d = host;
        if (h == null || d == null) return;
        try {
            h.sendReport(d, REPORT_ID, new byte[]{(byte) buttons, (byte) dx, (byte) dy, (byte) wheel});
        } catch (SecurityException ignored) {
        }
    }

    // ---------------------------------------------------------------- helpers

    private static int clamp(int v) {
        return Math.max(-127, Math.min(127, v));
    }

    static String name(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n != null ? n : d.getAddress();
        } catch (SecurityException e) {
            return "device";
        }
    }

    private void status(String msg, boolean connected) {
        if (stopped) return;
        main.post(() -> {
            if (!stopped) listener.onStatus(msg, connected);
        });
    }
}
