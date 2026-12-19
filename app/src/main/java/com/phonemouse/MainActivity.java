package com.phonemouse;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements MouseSender.StatusListener {

    private static final int MODE_BLUETOOTH = 0;
    private static final int MODE_NETWORK = 1;
    private static final int REQ_PERMS = 1;
    private static final int REQ_ENABLE_BT = 2;

    private SharedPreferences prefs;
    private MouseSender sender;
    private int mode = -1;

    private TextView statusText;
    private View statusDot;
    private Button btnConnect, btnVisible;
    private TouchpadView touchpad;
    private RadioGroup modeGroup;
    private AirMouse air;
    private Switch airSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("phonemouse", MODE_PRIVATE);

        statusText = findViewById(R.id.statusText);
        statusDot = findViewById(R.id.statusDot);
        btnConnect = findViewById(R.id.btnConnect);
        btnVisible = findViewById(R.id.btnVisible);
        touchpad = findViewById(R.id.touchpad);
        modeGroup = findViewById(R.id.modeGroup);

        air = new AirMouse(this, (dx, dy) -> {
            if (sender != null) sender.move(dx, dy);
        });
        airSwitch = findViewById(R.id.airMouse);

        setupTouchpad();
        setupButtons();
        setupSettings();
        setupAirMouse();

        btnConnect.setOnClickListener(v -> pickBluetoothHost());
        btnVisible.setOnClickListener(v -> makeDiscoverable());
        findViewById(R.id.btnHelp).setOnClickListener(v -> showHelp());

        int saved = prefs.getInt("mode", MODE_BLUETOOTH);
        modeGroup.check(saved == MODE_NETWORK ? R.id.modeNetwork : R.id.modeBluetooth);
        modeGroup.setOnCheckedChangeListener((g, id) ->
                switchMode(id == R.id.modeNetwork ? MODE_NETWORK : MODE_BLUETOOTH));
        switchMode(saved);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (airSwitch.isChecked()) air.start();
    }

    @Override
    protected void onPause() {
        air.stop(); // don't move the cursor while the app is in the background
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        air.stop();
        stopSender();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- modes

    private void switchMode(int newMode) {
        stopSender();
        mode = newMode;
        prefs.edit().putInt("mode", newMode).apply();
        boolean bt = newMode == MODE_BLUETOOTH;
        btnConnect.setVisibility(bt ? View.VISIBLE : View.GONE);
        btnVisible.setVisibility(bt ? View.VISIBLE : View.GONE);
        if (bt) startBluetooth();
        else startNetwork();
    }

    private void stopSender() {
        if (sender != null) {
            sender.stop();
            sender = null;
        }
    }

    private void startNetwork() {
        sender = new NetworkMouse(this);
        sender.start();
    }

    private void startBluetooth() {
        String[] needed = missingBluetoothPermissions();
        if (needed.length > 0) {
            onStatus("Bluetooth permission needed. Please allow it.", false);
            requestPermissions(needed, REQ_PERMS);
            return;
        }
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            onStatus("This phone has no Bluetooth. Use USB cable / Wi-Fi mode.", false);
            return;
        }
        if (!adapter.isEnabled()) {
            onStatus("Turning on Bluetooth...", false);
            try {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
            } catch (SecurityException | ActivityNotFoundException e) {
                onStatus("Please turn on Bluetooth, then pick Bluetooth mode again.", false);
            }
            return;
        }
        sender = new BluetoothMouse(this, this);
        sender.start();
    }

    private String[] missingBluetoothPermissions() {
        List<String> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                list.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED)
                list.add(Manifest.permission.BLUETOOTH_ADVERTISE);
        }
        return list.toArray(new String[0]);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS || mode != MODE_BLUETOOTH) return;
        if (missingBluetoothPermissions().length == 0) {
            startBluetooth();
        } else {
            onStatus("Without Bluetooth permission only USB cable / Wi-Fi mode works. "
                    + "You can allow it in Settings > Apps > Phone Mouse > Permissions.", false);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE_BT && mode == MODE_BLUETOOTH && sender == null) {
            if (resultCode == RESULT_OK) startBluetooth();
            else onStatus("Bluetooth is off. Turn it on, or use USB cable / Wi-Fi mode.", false);
        }
    }

    // ---------------------------------------------------------------- Bluetooth actions

    private void pickBluetoothHost() {
        if (!(sender instanceof BluetoothMouse)) {
            startBluetooth();
            return;
        }
        BluetoothMouse bt = (BluetoothMouse) sender;
        List<BluetoothDevice> devices = bt.bondedDevices();
        if (devices.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No paired PC yet")
                    .setMessage("First pair from Windows:\n\n1. Tap 'Make visible' here.\n"
                            + "2. On Windows: Settings > Bluetooth & devices > Add device > Bluetooth.\n"
                            + "3. Pick this phone and confirm the code on both screens.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String[] names = new String[devices.size()];
        for (int i = 0; i < names.length; i++) names[i] = BluetoothMouse.name(devices.get(i));
        new AlertDialog.Builder(this)
                .setTitle("Connect to which PC?")
                .setItems(names, (d, which) -> bt.connectTo(devices.get(which)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    @SuppressLint("MissingPermission")
    private void makeDiscoverable() {
        Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120);
        try {
            startActivity(i);
        } catch (SecurityException | ActivityNotFoundException e) {
            Toast.makeText(this, "Open Bluetooth settings on the phone to make it visible.",
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- input

    private void setupTouchpad() {
        touchpad.setCallbacks(new TouchpadView.Callbacks() {
            @Override
            public void onMove(int dx, int dy) {
                if (sender != null) sender.move(dx, dy);
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupButtons() {
        bindButton(findViewById(R.id.btnLeft), MouseSender.LEFT);
        bindButton(findViewById(R.id.btnRight), MouseSender.RIGHT);

        // Scroll strip: swipe up/down with one finger.
        View strip = findViewById(R.id.scrollStrip);
        final float step = 28 * getResources().getDisplayMetrics().density;
        strip.setOnTouchListener(new View.OnTouchListener() {
            float lastY, rem;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastY = e.getY();
                        rem = 0;
                        v.setPressed(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dy = e.getY() - lastY;
                        lastY = e.getY();
                        // Swipe up -> page goes down, swipe down -> page goes up (like a phone screen).
                        rem += dy / step;
                        int n = (int) rem;
                        if (n != 0) {
                            rem -= n;
                            if (sender != null) sender.scroll(n);
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        break;
                }
                return true;
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindButton(View v, int button) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.setPressed(true);
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (sender != null) sender.button(button, true);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.setPressed(false);
                    if (sender != null) sender.button(button, false);
                    break;
            }
            return true;
        });
    }

    private void setupSettings() {
        SeekBar speed = findViewById(R.id.speed);
        speed.setProgress(prefs.getInt("speed", 12));
        touchpad.setSensitivity(speedFrom(speed.getProgress()));
        air.setSensitivity(speedFrom(speed.getProgress()));

        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                touchpad.setSensitivity(speedFrom(p));
                air.setSensitivity(speedFrom(p));
                prefs.edit().putInt("speed", p).apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
    }

    private void setupAirMouse() {
        if (!air.isAvailable()) {
            airSwitch.setEnabled(false);
            airSwitch.setText("Air mouse (no sensor)");
            return;
        }
        airSwitch.setOnCheckedChangeListener((b, on) -> {
            if (on) {
                air.start();
                Toast.makeText(this, air.usesGyro()
                                ? "Air mouse ON: turn the phone left/right, tilt it up/down"
                                : "Air mouse ON (tilt mode): tilt the phone to move. "
                                + "Switch off/on to reset the rest position.",
                        Toast.LENGTH_LONG).show();
            } else {
                air.stop();
            }
        });
    }

    /** 0..40 -> 0.3x .. 4.3x */
    private static float speedFrom(int progress) {
        return 0.3f + progress / 10f;
    }

    // ---------------------------------------------------------------- status + help

    @Override
    public void onStatus(String message, boolean connected) {
        statusText.setText(message);
        statusDot.getBackground().mutate().setTint(getColor(connected ? R.color.ok : R.color.off));
    }

    private void showHelp() {
        String msg = "BLUETOOTH (no software needed on Windows)\n"
                + "1. Choose Bluetooth mode, tap 'Make visible'.\n"
                + "2. Windows: Settings > Bluetooth & devices > Add device > Bluetooth > pick this phone.\n"
                + "3. If the phone was paired before, remove it on Windows first, then pair again.\n"
                + "4. Next time just open the app and tap 'Connect to PC'.\n\n"
                + "USB CABLE (needs PhoneMouse.bat on Windows)\n"
                + "Option A - USB debugging: enable Developer options > USB debugging, plug the cable, "
                + "run PhoneMouse.bat. It connects through adb automatically.\n"
                + "Option B - USB tethering: plug the cable, turn on USB tethering in phone settings, "
                + "run PhoneMouse.bat and type the phone IP shown here.\n\n"
                + "WI-FI\n"
                + "Phone and PC on the same Wi-Fi, run PhoneMouse.bat, type the phone IP.\n\n"
                + "CONTROLS\n"
                + "Touchpad = move the cursor. LEFT / RIGHT = click. "
                + "Swipe up/down on the SCROLL strip = scroll.\n\n"
                + "AIR MOUSE\n"
                + "Switch on 'Air mouse', hold the phone like a TV remote pointing at the screen. "
                + "Turn it left/right and tilt it up/down to move the cursor. "
                + "Switch it off when you put the phone down. Phones without a gyroscope use "
                + "tilt mode: tilt the phone and the cursor keeps moving that way.";
        new AlertDialog.Builder(this)
                .setTitle("How to connect")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }
}
