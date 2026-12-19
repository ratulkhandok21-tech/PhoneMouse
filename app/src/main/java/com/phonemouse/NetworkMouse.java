package com.phonemouse;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * USB cable / Wi-Fi mode. The phone runs a tiny TCP server on port 5050;
 * the PhoneMouse.ps1 helper on Windows connects to it (through the USB cable
 * with adb, through USB tethering, or over Wi-Fi) and moves the real cursor.
 *
 * Protocol, one line per action:
 *   M dx dy      move
 *   B L|R|M 1|0  button down/up
 *   W n          wheel notches (+ up, - down)
 */
public class NetworkMouse implements MouseSender {

    public static final int PORT = 5050;

    private final StatusListener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sendExec = Executors.newSingleThreadExecutor();

    private volatile boolean running;
    private volatile ServerSocket server;
    private volatile Socket client;
    private volatile OutputStream out;

    public NetworkMouse(StatusListener listener) {
        this.listener = listener;
    }

    @Override
    public void start() {
        running = true;
        Thread t = new Thread(this::acceptLoop, "PhoneMouse-server");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void stop() {
        running = false;
        closeClient();
        try {
            ServerSocket s = server;
            if (s != null) s.close();
        } catch (IOException ignored) {
        }
        sendExec.shutdown();
    }

    @Override
    public boolean isConnected() {
        return out != null;
    }

    private void acceptLoop() {
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
            server = s;
            status(waitingText(), false);
            while (running) {
                Socket c = s.accept();
                c.setTcpNoDelay(true);
                closeClient();
                client = c;
                out = new BufferedOutputStream(c.getOutputStream());
                String who = c.getInetAddress().isLoopbackAddress()
                        ? "PC (USB cable)" : "PC " + c.getInetAddress().getHostAddress();
                status("Connected to " + who + ". Use the touchpad!", true);
                watchForDisconnect(c);
            }
        } catch (IOException e) {
            if (running) status("Server error: " + e.getMessage(), false);
        }
    }

    /** The PC never sends anything, so a read returning -1 means it went away. */
    private void watchForDisconnect(Socket c) {
        Thread t = new Thread(() -> {
            try {
                InputStream in = c.getInputStream();
                //noinspection StatementWithEmptyBody
                while (in.read() != -1) { }
            } catch (IOException ignored) {
            }
            if (client == c) {
                closeClient();
                if (running) status("PC disconnected.\n" + waitingText(), false);
            }
        }, "PhoneMouse-watch");
        t.setDaemon(true);
        t.start();
    }

    private synchronized void closeClient() {
        out = null;
        Socket c = client;
        client = null;
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void send(String line) {
        if (sendExec.isShutdown()) return;
        sendExec.execute(() -> {
            OutputStream o = out;
            if (o == null) return;
            try {
                o.write(line.getBytes(StandardCharsets.US_ASCII));
                o.flush();
            } catch (IOException e) {
                closeClient();
                if (running) status("PC disconnected.\n" + waitingText(), false);
            }
        });
    }

    @Override
    public void move(int dx, int dy) {
        if (dx != 0 || dy != 0) send("M " + dx + " " + dy + "\n");
    }

    @Override
    public void button(int button, boolean down) {
        String b = button == LEFT ? "L" : button == RIGHT ? "R" : "M";
        send("B " + b + " " + (down ? 1 : 0) + "\n");
    }

    @Override
    public void scroll(int notches) {
        if (notches != 0) send("W " + notches + "\n");
    }

    // ---------------------------------------------------------------- helpers

    private String waitingText() {
        StringBuilder sb = new StringBuilder("Waiting for PC on port " + PORT + ".");
        List<String> ips = localIpv4Addresses();
        if (!ips.isEmpty()) {
            sb.append("\nPhone IP: ");
            sb.append(String.join(",  ", ips));
        }
        sb.append("\nRun PhoneMouse.bat on Windows.");
        return sb.toString();
    }

    static List<String> localIpv4Addresses() {
        List<String> result = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        result.add(a.getHostAddress() + " (" + ni.getName() + ")");
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private void status(String msg, boolean connected) {
        if (!running) return;
        main.post(() -> {
            if (running) listener.onStatus(msg, connected);
        });
    }
}
