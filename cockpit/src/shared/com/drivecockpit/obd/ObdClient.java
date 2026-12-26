package com.drivecockpit.obd;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import com.drivecockpit.config.VariantConfig;
import com.drivecockpit.config.VehicleProfile;
import com.drivecockpit.system.CockpitLogger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Production-grade ELM327 OBD-II client supporting:
 * - Master Enable / Disable toggle persisted across restarts
 * - ELM327 v1.5 Bluetooth Classic SPP (3-stage RFCOMM fallback: secure -> insecure -> ch.1)
 * - Wi-Fi TCP (ESP32 192.168.4.1:35000 & commercial Vgate/ELM327 Wi-Fi 192.168.0.10:35000)
 * - Android 12+ BLUETOOTH_CONNECT runtime permission awareness
 * - Auto-reconnect with bounded backoff & unsupported-PID caching
 * - Configurable transmission gear estimation (Manual 5-spd, Manual 6-spd, Automatic)
 * - DTC read (mode 03) & clear (mode 04) diagnostics
 */
public class ObdClient {
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F960134");

    public static final int MODE_DISABLED = 0;
    public static final int MODE_BLUETOOTH = 1;
    public static final int MODE_WIFI_TCP = 2;

    public static final String WIFI_ESP32_HOST = "192.168.4.1";
    public static final String WIFI_VGATE_HOST = "192.168.0.10";
    public static final int WIFI_DEFAULT_PORT = 35000;

    private static final String KEY_MODE = "obd_mode";
    private static final String KEY_AUTO_CONNECT = "obd_auto_connect";
    private static final String KEY_BT_ADDR = "obd_bt_addr";
    private static final String KEY_BT_NAME = "obd_bt_name";
    private static final String KEY_WIFI_HOST = "obd_wifi_host";
    private static final String KEY_WIFI_PORT = "obd_wifi_port";

    public static class ObdData {
        public volatile boolean connected;
        public volatile boolean enabled;
        public volatile int mode = MODE_DISABLED;
        public volatile String status = "OBD Disabled";
        public volatile String deviceName = "";
        public volatile String adapterVersion = "";
        public volatile String protocolName = "";
        public volatile int rpm = -1;
        public volatile int coolantC = -999;
        public volatile float batteryV = -1f;
        public volatile int ecuSpeedKmh = -1;
        public volatile int engineLoadPct = -1;
        public volatile int throttlePct = -1;
        public volatile int fuelLevelPct = -1;
        public volatile int intakeAirC = -999;
        public volatile int timingAdvDeg = -999;
        public volatile float mafGps = -1f;
        public volatile int engineRuntimeSec = -1;
        public volatile int baroKpa = -1;
        public volatile int stftPct = -999;
        public volatile int ltftPct = -999;
        public volatile int oilTempC = -999;
        public volatile int simBrakePct = -1;
        public volatile String estimatedGear = "--";
        public volatile int reconnectAttempts;
        public volatile long lastUpdateMs;
        public volatile List<String> dtcCodes = new ArrayList<>();
    }

    public final ObdData data = new ObdData();
    private final SharedPreferences prefs;
    private volatile int transmissionMode = VariantConfig.DEFAULT_TRANSMISSION;
    private volatile boolean autoReconnect = true;
    private volatile boolean running;
    private volatile boolean pendingReadDtc;
    private volatile boolean pendingClearDtc;
    private volatile boolean demoRunning;
    private Thread worker;
    private Thread demoWorker;
    private BluetoothSocket btSocket;
    private Socket tcpSocket;

    public ObdClient() {
        this.prefs = null;
        this.data.mode = VariantConfig.DEFAULT_OBD_MODE;
        this.data.enabled = this.data.mode != MODE_DISABLED;
        this.data.status = this.data.enabled ? "OBD Ready (Tap Connect)" : "OBD Disabled";
    }

    public ObdClient(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(VariantConfig.PREFS_UI, Context.MODE_PRIVATE);
        this.data.mode = prefs.getInt(KEY_MODE, VariantConfig.DEFAULT_OBD_MODE);
        this.data.enabled = this.data.mode != MODE_DISABLED;
        this.autoReconnect = prefs.getBoolean(KEY_AUTO_CONNECT, true);
        refreshIdleStatus();
    }

    public void setTransmissionMode(int mode) {
        this.transmissionMode = mode;
    }

    public int getMode() {
        return data.mode;
    }

    public boolean isEnabled() {
        return data.enabled && data.mode != MODE_DISABLED;
    }

    public boolean isAutoReconnect() {
        return autoReconnect;
    }

    public void setAutoReconnect(boolean enable) {
        this.autoReconnect = enable;
        if (prefs != null) prefs.edit().putBoolean(KEY_AUTO_CONNECT, enable).apply();
    }

    public String getSavedBtAddress() {
        return prefs != null ? prefs.getString(KEY_BT_ADDR, "") : "";
    }

    public String getSavedBtName() {
        return prefs != null ? prefs.getString(KEY_BT_NAME, "") : "";
    }

    public String getSavedWifiHost() {
        return prefs != null ? prefs.getString(KEY_WIFI_HOST, WIFI_ESP32_HOST) : WIFI_ESP32_HOST;
    }

    public int getSavedWifiPort() {
        return prefs != null ? prefs.getInt(KEY_WIFI_PORT, WIFI_DEFAULT_PORT) : WIFI_DEFAULT_PORT;
    }

    public void setMode(int mode) {
        if (mode < MODE_DISABLED || mode > MODE_WIFI_TCP) mode = MODE_DISABLED;
        data.mode = mode;
        data.enabled = mode != MODE_DISABLED;
        if (prefs != null) prefs.edit().putInt(KEY_MODE, mode).apply();
        if (!data.enabled) {
            disconnect();
            clearLiveMetrics();
            data.status = "OBD Disabled";
        } else {
            refreshIdleStatus();
        }
    }

    public static String modeLabel(int mode) {
        switch (mode) {
            case MODE_BLUETOOTH: return "Bluetooth (v1.5)";
            case MODE_WIFI_TCP: return "Wi-Fi TCP";
            default: return "Disabled";
        }
    }

    private void refreshIdleStatus() {
        if (data.connected) return;
        if (!data.enabled) {
            data.status = "OBD Disabled";
        } else if (data.mode == MODE_BLUETOOTH) {
            String nm = getSavedBtName();
            data.status = !nm.isEmpty() ? ("BT Ready: " + nm) : "BT v1.5 Ready (Tap Connect)";
        } else {
            data.status = "Wi-Fi Ready (" + getSavedWifiHost() + ":" + getSavedWifiPort() + ")";
        }
    }

    public boolean hasBluetoothConnectPermission(Context ctx) {
        if (ctx == null) return true;
        if (Build.VERSION.SDK_INT >= 31) {
            return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public void autoConnectIfEnabled(Context ctx) {
        if (!isEnabled() || !autoReconnect || data.connected || running) return;
        if (data.mode == MODE_BLUETOOTH) {
            String addr = getSavedBtAddress();
            if (addr == null || addr.isEmpty() || !hasBluetoothConnectPermission(ctx)) return;
            try {
                BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                if (bt == null || !bt.isEnabled()) {
                    data.status = "BT Off — enable Bluetooth for OBD";
                    return;
                }
                BluetoothDevice dev = bt.getRemoteDevice(addr);
                if (dev != null) connectBluetooth(dev);
            } catch (Throwable ignored) {}
        } else if (data.mode == MODE_WIFI_TCP) {
            connectTcp(getSavedWifiHost(), getSavedWifiPort());
        }
    }

    public List<BluetoothDevice> listPairedCandidates(Context ctx) {
        List<BluetoothDevice> prioritized = new ArrayList<>();
        List<BluetoothDevice> others = new ArrayList<>();
        if (!hasBluetoothConnectPermission(ctx)) return prioritized;
        try {
            BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
            if (bt == null || !bt.isEnabled()) return prioritized;
            Set<BluetoothDevice> bonded = bt.getBondedDevices();
            if (bonded == null) return prioritized;
            for (BluetoothDevice d : bonded) {
                String n = "";
                try { n = d.getName() != null ? d.getName().toUpperCase(Locale.ROOT) : ""; }
                catch (SecurityException ignored) {}
                if (isLikelyObdName(n)) {
                    prioritized.add(d);
                } else {
                    others.add(d);
                }
            }
        } catch (SecurityException ignored) {}
        prioritized.addAll(others);
        return prioritized;
    }

    public static boolean isLikelyObdName(String name) {
        if (name == null) return false;
        String n = name.toUpperCase(Locale.ROOT);
        return n.contains("OBD") || n.contains("ELM") || n.contains("V1.5") || n.contains("V2.1")
                || n.contains("VGATE") || n.contains("ICAR") || n.contains("V-LINK")
                || n.contains("KONNWEI") || n.contains("BAFX") || n.contains("CARISTA")
                || n.contains("SCAN") || n.contains("ESP32") || n.contains("VEEPEAK");
    }

    public synchronized void connectBluetooth(final BluetoothDevice device) {
        if (device == null) {
            data.status = "Select a paired ELM327 BT device";
            return;
        }
        setMode(MODE_BLUETOOTH);
        disconnect();

        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) {
            data.status = "No Bluetooth hardware";
            return;
        }
        try {
            if (!bt.isEnabled()) {
                data.status = "Bluetooth is OFF — enable BT & pair ELM327";
                return;
            }
        } catch (SecurityException se) {
            data.status = "Bluetooth permission required";
            return;
        }

        String name = "ELM327 v1.5";
        String addr = "";
        try {
            if (device.getName() != null && !device.getName().isEmpty()) name = device.getName();
            addr = device.getAddress() != null ? device.getAddress() : "";
        } catch (SecurityException ignored) {}

        data.deviceName = name;
        data.reconnectAttempts = 0;
        if (prefs != null && !addr.isEmpty()) {
            prefs.edit().putString(KEY_BT_ADDR, addr).putString(KEY_BT_NAME, name).apply();
        }
        data.status = "Connecting BT: " + name + "...";
        running = true;

        worker = new Thread(new Runnable() {
            @Override public void run() { runBtLoopWithRetry(device); }
        }, "DriveCockpit-OBD-BT");
        worker.start();
    }

    /** Connects to an ESP32 or commercial Wi-Fi ELM327 bridge over TCP. */
    public synchronized void connectTcp(final String host, final int port) {
        final String targetHost = (host != null && !host.trim().isEmpty()) ? host.trim() : WIFI_ESP32_HOST;
        final int targetPort = port > 0 ? port : WIFI_DEFAULT_PORT;
        setMode(MODE_WIFI_TCP);
        disconnect();

        if (prefs != null) {
            prefs.edit().putString(KEY_WIFI_HOST, targetHost).putInt(KEY_WIFI_PORT, targetPort).apply();
        }
        data.deviceName = "Wi-Fi (" + targetHost + ":" + targetPort + ")";
        data.reconnectAttempts = 0;
        data.status = "Connecting " + data.deviceName + "...";
        running = true;

        worker = new Thread(new Runnable() {
            @Override public void run() { runTcpLoopWithRetry(targetHost, targetPort); }
        }, "DriveCockpit-OBD-TCP");
        worker.start();
    }

    private synchronized void closeActiveSockets() {
        data.connected = false;
        if (btSocket != null) {
            try { btSocket.close(); } catch (IOException ignored) {}
            btSocket = null;
        }
        if (tcpSocket != null) {
            try { tcpSocket.close(); } catch (IOException ignored) {}
            tcpSocket = null;
        }
    }

    public boolean isDemoRunning() {
        return demoRunning;
    }

    /**
     * Built-in animated ELM327 v1.5 driving simulation so users & reviewers can preview
     * live RPM sweeps, gear shifts, throttle, coolant warning, fuel alert, and DTC banners
     * before connecting a physical adapter.
     */
    public synchronized void startDemoSimulation() {
        disconnect();
        data.enabled = true;
        data.mode = MODE_BLUETOOTH;
        data.connected = true;
        data.adapterVersion = "ELM327 v1.5 (Demo)";
        data.protocolName = "ISO 15765-4 (CAN 11/500)";
        data.deviceName = "Demo Simulator";
        data.status = "Demo Live • ELM327 v1.5";
        demoRunning = true;

        demoWorker = new Thread(new Runnable() {
            @Override
            public void run() {
                float t = 0f;
                int dtcTick = 0;
                while (demoRunning) {
                    // Realistic acceleration -> highway cruise -> brake -> hot warning -> cool recovery cycle
                    float cycle = (t % 28f);
                    int spd;
                    int rpm;
                    int thr;
                    int ect;
                    int fuel;
                    int brake = 0;
                    float volt;
                    List<String> dtcs = new ArrayList<>();

                    if (cycle < 7f) {
                        // 1. Calm idle recovery (nominal)
                        spd = 0;
                        rpm = Math.round(840f + 35f * (float) Math.sin(t * 3.1f));
                        thr = 12;
                        brake = 10;
                        ect = 90;
                        fuel = 68;
                        volt = 14.3f;
                    } else if (cycle < 14f) {
                        // 2. Hard acceleration -> redline shift sweep
                        float p = (cycle - 7f) / 7f;
                        spd = Math.round(16f + 92f * p);
                        float sub = (p < 0.72f) ? (p / 0.72f) : ((p - 0.72f) / 0.28f);
                        rpm = Math.round(2400f + 4300f * sub); // sweeps all the way past 6,100 RPM redline!
                        thr = Math.round(62f + 34f * sub);
                        brake = 0;
                        ect = Math.round(92f + 6f * p);
                        fuel = 58;
                        volt = 14.2f;
                    } else if (cycle < 19f) {
                        // 3. Hard braking / deceleration
                        float p = (cycle - 14f) / 5f;
                        spd = Math.round(108f * (1f - p * 0.75f));
                        rpm = Math.round(4800f * (1f - p * 0.62f));
                        thr = 4;
                        brake = Math.round(78f * (float) Math.sin(Math.min(1f, p) * Math.PI * 0.85f + 0.15f));
                        ect = 96;
                        fuel = 55;
                        volt = 14.0f;
                    } else if (cycle < 24f) {
                        // 4. WARN state: Hot engine + Low Fuel + O2 DTC P0133
                        float p = (cycle - 19f) / 5f;
                        spd = Math.round(58f + 12f * p);
                        rpm = Math.round(2900f + 900f * p);
                        thr = 48;
                        brake = 0;
                        ect = Math.round(103f + 4f * p);
                        fuel = 10;
                        volt = 11.7f;
                        dtcs.add("P0133");
                    } else {
                        // 5. CRITICAL state: Overheat 111°C + Misfire P0301 + Critical Fuel
                        float p = (cycle - 24f) / 4f;
                        spd = Math.round(35f * (1f - p * 0.6f));
                        rpm = Math.round(1900f + 1200f * p);
                        thr = 18;
                        brake = 45;
                        ect = 111;
                        fuel = 5;
                        volt = 11.0f;
                        dtcs.add("P0301");
                    }

                    data.ecuSpeedKmh = spd;
                    data.rpm = rpm;
                    data.throttlePct = thr;
                    data.simBrakePct = brake;
                    data.engineLoadPct = Math.min(98, Math.round(thr * 0.85f + 10));
                    data.coolantC = ect;
                    data.fuelLevelPct = fuel;
                    data.batteryV = volt;
                    data.intakeAirC = 36 + (ect > 100 ? 12 : 0);
                    data.timingAdvDeg = Math.round(12f + (rpm - 800) / 380f);
                    data.mafGps = 2.6f + (rpm / 1000f) * (thr / 100f) * 14.5f;
                    data.engineRuntimeSec = Math.round(t * 25f) + 420;
                    data.baroKpa = 87; // ~1,300m Kathmandu valley altitude
                    data.stftPct = Math.round(2f * (float) Math.sin(t * 0.7f));
                    data.ltftPct = 1;
                    data.oilTempC = ect + 5;
                    data.estimatedGear = estimateGear(rpm, spd, transmissionMode);
                    data.dtcCodes = dtcs;
                    data.lastUpdateMs = System.currentTimeMillis();
                    data.status = "Demo Live • " + data.protocolName;

                    dtcTick++;
                    t += 0.12f;
                    if (!sleepInterruptibly(120)) break;
                }
            }
        }, "DriveCockpit-OBD-Demo");
        demoWorker.start();
    }

    public synchronized void stopDemoSimulation() {
        demoRunning = false;
        if (demoWorker != null) {
            demoWorker.interrupt();
            demoWorker = null;
        }
    }

    public synchronized void disconnect() {
        stopDemoSimulation();
        running = false;
        closeActiveSockets();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        refreshIdleStatus();
    }

    public void clearLiveMetrics() {
        data.rpm = -1;
        data.coolantC = -999;
        data.batteryV = -1f;
        data.ecuSpeedKmh = -1;
        data.engineLoadPct = -1;
        data.throttlePct = -1;
        data.fuelLevelPct = -1;
        data.intakeAirC = -999;
        data.timingAdvDeg = -999;
        data.mafGps = -1f;
        data.engineRuntimeSec = -1;
        data.baroKpa = -1;
        data.stftPct = -999;
        data.ltftPct = -999;
        data.oilTempC = -999;
        data.simBrakePct = -1;
        data.estimatedGear = "--";
        data.adapterVersion = "";
        data.protocolName = "";
        data.lastUpdateMs = 0L;
    }

    public void requestReadDtcs() { pendingReadDtc = true; }
    public void requestClearDtcs() { pendingClearDtc = true; }

    private void runBtLoopWithRetry(BluetoothDevice device) {
        int backoffMs = 2500;
        while (running && data.enabled && data.mode == MODE_BLUETOOTH) {
            try {
                try {
                    BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
                    if (bt != null) bt.cancelDiscovery();
                } catch (Throwable ignored) {}

                BluetoothSocket sock = openBtSocketWithFallbacks(device);
                synchronized (this) {
                    if (!running) {
                        try { sock.close(); } catch (IOException ignored) {}
                        return;
                    }
                    btSocket = sock;
                }
                backoffMs = 2500;
                data.reconnectAttempts = 0;
                runElmStream(sock.getInputStream(), sock.getOutputStream());
            } catch (InterruptedException ie) {
                break;
            } catch (Throwable t) {
                closeActiveSockets();
                if (!running) break;
                data.status = "BT OBD Retry (" + safeMsg(t) + ")";
                if (!autoReconnect) {
                    data.status = "BT OBD Error: " + safeMsg(t);
                    break;
                }
                data.reconnectAttempts++;
                if (!sleepInterruptibly(backoffMs)) break;
                backoffMs = Math.min(15000, backoffMs + 2500);
            }
        }
        closeActiveSockets();
    }

    /**
     * 3-stage Bluetooth Classic RFCOMM connection tailored for ELM327 v1.5 clones
     * and Android aftermarket head units with strict/quirky SDP stacks:
     *   1) Standard secure SPP RFCOMM
     *   2) Insecure SPP RFCOMM (avoids auth rejection on PIN-less/1234 head-unit stacks)
     *   3) Reflection channel-1 RFCOMM (bypasses broken SDP discovery on cheap v1.5 chips)
     */
    private BluetoothSocket openBtSocketWithFallbacks(BluetoothDevice device) throws IOException {
        IOException last = null;
        try {
            BluetoothSocket s = device.createRfcommSocketToServiceRecord(SPP_UUID);
            s.connect();
            return s;
        } catch (IOException e) {
            last = e;
            data.status = "Trying insecure SPP...";
        } catch (SecurityException se) {
            throw new IOException("Bluetooth permission denied", se);
        }

        try {
            BluetoothSocket s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
            s.connect();
            return s;
        } catch (IOException e) {
            last = e;
            data.status = "Trying RFCOMM ch.1...";
        } catch (SecurityException se) {
            throw new IOException("Bluetooth permission denied", se);
        }

        try {
            Method m = device.getClass().getMethod("createRfcommSocket", int.class);
            BluetoothSocket s = (BluetoothSocket) m.invoke(device, 1);
            if (s != null) {
                s.connect();
                return s;
            }
        } catch (Throwable t) {
            if (t instanceof IOException) last = (IOException) t;
            else last = new IOException("RFCOMM ch.1 failed: " + safeMsg(t), t);
        }
        throw last != null ? last : new IOException("Unable to open Bluetooth SPP socket");
    }

    private void runTcpLoopWithRetry(String host, int port) {
        int backoffMs = 2500;
        while (running && data.enabled && data.mode == MODE_WIFI_TCP) {
            try {
                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, port), 3500);
                s.setSoTimeout(3000);
                synchronized (this) {
                    if (!running) {
                        try { s.close(); } catch (IOException ignored) {}
                        return;
                    }
                    tcpSocket = s;
                }
                backoffMs = 2500;
                data.reconnectAttempts = 0;
                runElmStream(s.getInputStream(), s.getOutputStream());
            } catch (InterruptedException ie) {
                break;
            } catch (Throwable t) {
                closeActiveSockets();
                if (!running) break;
                if (!autoReconnect) {
                    data.status = "OBD Wi-Fi Error: " + safeMsg(t);
                    break;
                }
                data.reconnectAttempts++;
                data.status = "Wi-Fi Retry #" + data.reconnectAttempts + " (" + host + ")";
                if (!sleepInterruptibly(backoffMs)) break;
                backoffMs = Math.min(15000, backoffMs + 2500);
            }
        }
        closeActiveSockets();
    }

    private void runElmStream(InputStream in, OutputStream out) throws IOException, InterruptedException {
        data.status = "Initializing ELM327...";

        // Drain stale bytes if any are sitting in the adapter UART buffer
        drainInput(in);

        String resetResp = sendCmd(in, out, "ATZ", 1200);
        data.adapterVersion = extractAdapterVersion(resetResp);

        sendCmd(in, out, "ATE0", 250);
        sendCmd(in, out, "ATL0", 200);
        sendCmd(in, out, "ATS0", 200);
        sendCmd(in, out, "ATH0", 200);
        sendCmd(in, out, "ATAT1", 200);
        sendCmd(in, out, "ATSP0", 500);

        if (data.adapterVersion.isEmpty()) {
            String ati = sendCmd(in, out, "ATI", 300);
            data.adapterVersion = extractAdapterVersion(ati);
        }
        String dp = sendCmd(in, out, "ATDP", 350);
        if (dp != null && !dp.isEmpty() && !dp.contains("?")) {
            data.protocolName = dp.replace("AUTO,", "").trim();
        }

        // Prime ECU bus check (many v1.5 clones need a moment to show SEARCHING... -> 4100...)
        String probe = sendCmd(in, out, "0100", 2500);
        if (probe != null && probe.contains("UNABLE TO CONNECT")) {
            data.status = "Adapter OK — Turn ignition ON";
        }

        data.connected = true;
        data.status = buildConnectedStatus();
        CockpitLogger.i("ObdClient", "Connected: " + data.status + " proto=" + data.protocolName + " fw=" + data.adapterVersion);

        Map<String, Integer> missCounts = new HashMap<>();
        int cycle = 0;
        int ioErrors = 0;

        while (running && data.enabled) {
            if (pendingClearDtc) {
                pendingClearDtc = false;
                sendCmd(in, out, "04", 700);
                data.dtcCodes = new ArrayList<>();
                CockpitLogger.i("ObdClient", "DTC clear (04) sent");
            }
            if (pendingReadDtc) {
                pendingReadDtc = false;
                String r = sendCmd(in, out, "03", 900);
                data.dtcCodes = parseDtcs(r);
                CockpitLogger.i("ObdClient", "DTC read (03): " + data.dtcCodes);
            }

            boolean gotAny = false;
            int[] rpmB = queryBytes(in, out, "010C", 0x41, 0x0C);
            if (rpmB != null && rpmB.length >= 2) {
                data.rpm = ((rpmB[0] * 256) + rpmB[1]) / 4;
                gotAny = true;
            }
            int[] spdB = queryBytes(in, out, "010D", 0x41, 0x0D);
            if (spdB != null && spdB.length >= 1) {
                data.ecuSpeedKmh = spdB[0];
                gotAny = true;
            }
            data.estimatedGear = estimateGear(data.rpm, data.ecuSpeedKmh, transmissionMode);

            if (shouldPoll(missCounts, "0111")) {
                int[] thrB = queryBytes(in, out, "0111", 0x41, 0x11);
                if (thrB != null && thrB.length >= 1) {
                    data.throttlePct = (thrB[0] * 100) / 255;
                    missCounts.put("0111", 0);
                    gotAny = true;
                } else {
                    bumpMiss(missCounts, "0111");
                }
            }

            if (cycle % 4 == 0) {
                if (shouldPoll(missCounts, "0105")) {
                    int[] ectB = queryBytes(in, out, "0105", 0x41, 0x05);
                    if (ectB != null && ectB.length >= 1) {
                        data.coolantC = ectB[0] - 40;
                        missCounts.put("0105", 0);
                        gotAny = true;
                    } else {
                        bumpMiss(missCounts, "0105");
                    }
                }

                String v = sendCmd(in, out, "ATRV", 250);
                Float parsedV = parseVoltage(v);
                if (parsedV != null) {
                    data.batteryV = parsedV;
                    gotAny = true;
                } else {
                    int[] vb = queryBytes(in, out, "0142", 0x41, 0x42);
                    if (vb != null && vb.length >= 2) {
                        data.batteryV = ((vb[0] * 256) + vb[1]) / 1000f;
                        gotAny = true;
                    }
                }
            }

            if (cycle % 6 == 1) {
                if (shouldPoll(missCounts, "0104")) {
                    int[] loadB = queryBytes(in, out, "0104", 0x41, 0x04);
                    if (loadB != null && loadB.length >= 1) {
                        data.engineLoadPct = (loadB[0] * 100) / 255;
                        missCounts.put("0104", 0);
                    } else bumpMiss(missCounts, "0104");
                }
                if (shouldPoll(missCounts, "010F")) {
                    int[] iatB = queryBytes(in, out, "010F", 0x41, 0x0F);
                    if (iatB != null && iatB.length >= 1) {
                        data.intakeAirC = iatB[0] - 40;
                        missCounts.put("010F", 0);
                    } else bumpMiss(missCounts, "010F");
                }
                if (shouldPoll(missCounts, "012F")) {
                    int[] fuelB = queryBytes(in, out, "012F", 0x41, 0x2F);
                    if (fuelB != null && fuelB.length >= 1) {
                        data.fuelLevelPct = (fuelB[0] * 100) / 255;
                        missCounts.put("012F", 0);
                    } else bumpMiss(missCounts, "012F");
                }
            }
            if (cycle % 10 == 2) {
                if (shouldPoll(missCounts, "010E")) {
                    int[] b = queryBytes(in, out, "010E", 0x41, 0x0E);
                    if (b != null && b.length >= 1) { data.timingAdvDeg = Math.round(b[0] / 2f - 64f); missCounts.put("010E", 0); }
                    else bumpMiss(missCounts, "010E");
                }
                if (shouldPoll(missCounts, "0110")) {
                    int[] b = queryBytes(in, out, "0110", 0x41, 0x10);
                    if (b != null && b.length >= 2) { data.mafGps = ((b[0] * 256) + b[1]) / 100f; missCounts.put("0110", 0); }
                    else bumpMiss(missCounts, "0110");
                }
                if (shouldPoll(missCounts, "0133")) {
                    int[] b = queryBytes(in, out, "0133", 0x41, 0x33);
                    if (b != null && b.length >= 1) { data.baroKpa = b[0]; missCounts.put("0133", 0); }
                    else bumpMiss(missCounts, "0133");
                }
                if (shouldPoll(missCounts, "0106")) {
                    int[] b = queryBytes(in, out, "0106", 0x41, 0x06);
                    if (b != null && b.length >= 1) { data.stftPct = Math.round((b[0] - 128) * 100f / 128f); missCounts.put("0106", 0); }
                    else bumpMiss(missCounts, "0106");
                }
                if (shouldPoll(missCounts, "0107")) {
                    int[] b = queryBytes(in, out, "0107", 0x41, 0x07);
                    if (b != null && b.length >= 1) { data.ltftPct = Math.round((b[0] - 128) * 100f / 128f); missCounts.put("0107", 0); }
                    else bumpMiss(missCounts, "0107");
                }
                if (shouldPoll(missCounts, "015C")) {
                    int[] b = queryBytes(in, out, "015C", 0x41, 0x5C);
                    if (b != null && b.length >= 1) { data.oilTempC = b[0] - 40; missCounts.put("015C", 0); }
                    else bumpMiss(missCounts, "015C");
                }
                if (shouldPoll(missCounts, "011F")) {
                    int[] b = queryBytes(in, out, "011F", 0x41, 0x1F);
                    if (b != null && b.length >= 2) { data.engineRuntimeSec = (b[0] * 256) + b[1]; missCounts.put("011F", 0); }
                    else bumpMiss(missCounts, "011F");
                }
            }

            if (gotAny) {
                data.lastUpdateMs = System.currentTimeMillis();
                ioErrors = 0;
                data.status = buildConnectedStatus();
            } else {
                ioErrors++;
                if (ioErrors >= 20) {
                    throw new IOException("ECU stopped responding");
                }
            }
            cycle++;
            Thread.sleep(160);
        }
    }

    private String buildConnectedStatus() {
        String ver = data.adapterVersion.isEmpty() ? "ELM327" : data.adapterVersion;
        if (!data.protocolName.isEmpty()) {
            return "Connected • " + ver + " (" + data.protocolName + ")";
        }
        return "Connected • " + ver;
    }

    private static boolean shouldPoll(Map<String, Integer> misses, String pid) {
        Integer m = misses.get(pid);
        return m == null || m < 6;
    }

    private static void bumpMiss(Map<String, Integer> misses, String pid) {
        Integer m = misses.get(pid);
        misses.put(pid, m == null ? 1 : (m + 1));
    }

    /** Backwards-compatible manual 5-speed gear estimator (EcoSport calibrated ratios). */
    public static String estimateManualGear(int rpm, int speedKmh) {
        return estimateGear(rpm, speedKmh, VehicleProfile.TRANS_MANUAL_5);
    }

    /** Estimates gear display from RPM, ECU speed, and configured transmission profile. */
    public static String estimateGear(int rpm, int speedKmh, int transMode) {
        if (rpm < 400) return transMode == VehicleProfile.TRANS_AUTO ? "P" : "--";
        if (speedKmh <= 2) return transMode == VehicleProfile.TRANS_AUTO ? "P/N" : "N";
        if (transMode == VehicleProfile.TRANS_AUTO) return "D";
        float ratio = rpm / (float) speedKmh;
        if (transMode == VehicleProfile.TRANS_MANUAL_6) {
            if (ratio >= 108f) return "1";
            if (ratio >= 66f) return "2";
            if (ratio >= 46f) return "3";
            if (ratio >= 35f) return "4";
            if (ratio >= 27f) return "5";
            return "6";
        }
        if (ratio >= 105f) return "1";
        if (ratio >= 62f) return "2";
        if (ratio >= 43f) return "3";
        if (ratio >= 32f) return "4";
        return "5";
    }

    static String extractAdapterVersion(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String[] lines = raw.split("[\\r\\n]+");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || "OK".equalsIgnoreCase(t) || "?".equals(t)) continue;
            if (t.toUpperCase(Locale.ROOT).contains("ELM") || t.toUpperCase(Locale.ROOT).contains("VGATE")) {
                return t;
            }
        }
        return "";
    }

    private void drainInput(InputStream in) {
        try {
            byte[] discard = new byte[128];
            int guard = 0;
            while (in.available() > 0 && guard < 8) {
                int n = in.read(discard);
                if (n <= 0) break;
                guard++;
            }
        } catch (Throwable ignored) {}
    }

    private String sendCmd(InputStream in, OutputStream out, String cmd, int waitMs) throws IOException, InterruptedException {
        out.write((cmd + "\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + Math.max(450, waitMs + 400);
        byte[] buf = new byte[128];
        while (System.currentTimeMillis() < deadline && running) {
            if (in.available() > 0) {
                int n = in.read(buf);
                if (n <= 0) break;
                String chunk = new String(buf, 0, n, StandardCharsets.US_ASCII);
                sb.append(chunk);
                if (chunk.indexOf('>') >= 0) break;
            } else {
                Thread.sleep(20);
            }
        }
        return sb.toString().replace(">", "").trim();
    }

    private int[] queryBytes(InputStream in, OutputStream out, String cmd, int modeResp, int pid) throws IOException, InterruptedException {
        String raw = sendCmd(in, out, cmd, 220);
        return parsePidBytes(raw, modeResp, pid);
    }

    public static int[] parsePidBytes(String raw, int modeResp, int pid) {
        if (raw == null || raw.isEmpty()) return null;
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.contains("NO DATA") || upper.contains("UNABLE TO CONNECT")
                || upper.contains("CAN ERROR") || upper.contains("BUS ERROR")
                || upper.contains("ERROR") || upper.contains("?")) {
            return null;
        }
        // Strip non-hex text like "SEARCHING..." or "BUS INIT: OK"
        String cleaned = upper.replace("SEARCHING", "").replace("BUS INIT: OK", "").replace("BUS INIT:", "");
        String hex = cleaned.replaceAll("[^0-9A-F]", "");
        String prefix = String.format(Locale.ROOT, "%02X%02X", modeResp, pid);
        int idx = hex.indexOf(prefix);
        if (idx < 0) return null;
        String payload = hex.substring(idx + 4);
        int count = payload.length() / 2;
        if (count <= 0) return null;
        int[] res = new int[count];
        for (int i = 0; i < count; i++) {
            res[i] = Integer.parseInt(payload.substring(i * 2, i * 2 + 2), 16);
        }
        return res;
    }

    public static Float parseVoltage(String s) {
        if (s == null) return null;
        String cleaned = s.replaceAll("[^0-9.]", "");
        if (cleaned.isEmpty()) return null;
        try {
            float v = Float.parseFloat(cleaned);
            return (v > 5f && v < 25f) ? v : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static List<String> parseDtcs(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.toUpperCase(Locale.ROOT).contains("NO DATA")) return out;
        String upper = raw.toUpperCase(Locale.ROOT);
        if (upper.contains("NO DATA")) return out;
        String cleaned = upper.replace("SEARCHING", "").replace("BUS INIT: OK", "").replace("BUS INIT:", "");
        String hex = cleaned.replaceAll("[^0-9A-F]", "");
        int idx = hex.indexOf("43");
        if (idx < 0) return out;
        String p = hex.substring(idx + 2);
        char[] prefixes = {'P', 'C', 'B', 'U'};
        for (int i = 0; i + 4 <= p.length(); i += 4) {
            String codeHex = p.substring(i, i + 4);
            if ("0000".equals(codeHex)) continue;
            int firstNib = Integer.parseInt(codeHex.substring(0, 1), 16);
            char letter = prefixes[(firstNib >> 2) & 0x3];
            int second = firstNib & 0x3;
            out.add(letter + String.valueOf(second) + codeHex.substring(1));
        }
        return out;
    }

    private boolean sleepInterruptibly(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException ignored) {
            return false;
        }
    }

    private static String safeMsg(Throwable t) {
        String m = t != null ? t.getMessage() : null;
        if (m == null || m.trim().isEmpty()) return "connection failed";
        return m.length() > 42 ? m.substring(0, 42) : m;
    }
}
