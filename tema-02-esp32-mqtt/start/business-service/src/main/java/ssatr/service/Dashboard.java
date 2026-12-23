package ssatr.service;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ultima stare cunoscută a fiecărui device. Este modificată de thread-urile
 * MessageProcessor și citită de CommandConsole, deci metodele sunt synchronized.
 */
public class Dashboard {

    private static class DeviceState {
        double lastTemperature = Double.NaN;
        long lastSeenMs;
        int alarms;
    }

    // TreeMap: device-urile apar sortate după id
    private final Map<String, DeviceState> devices = new TreeMap<>();

    public synchronized void onTelemetry(String deviceId, double temperature) {
        DeviceState s = state(deviceId);
        s.lastTemperature = temperature;
        s.lastSeenMs = System.currentTimeMillis();
    }

    public synchronized void onAlarm(String deviceId, double temperature) {
        DeviceState s = state(deviceId);
        s.lastTemperature = temperature;
        s.lastSeenMs = System.currentTimeMillis();
        s.alarms++;
    }

    public synchronized void onStatus(String deviceId) {
        state(deviceId).lastSeenMs = System.currentTimeMillis();
    }

    private DeviceState state(String deviceId) {
        return devices.computeIfAbsent(deviceId, id -> new DeviceState());
    }


    public synchronized void print() {
        if (devices.isEmpty()) {
            System.out.println("(niciun device nu a trimis mesaje încă)");
            return;
        }
        long now = System.currentTimeMillis();
        System.out.printf("%-12s %8s   %-16s %s%n", "DEVICE", "TEMP", "ULTIMUL MESAJ", "ALARME");
        for (Map.Entry<String, DeviceState> e : devices.entrySet()) {
            DeviceState s = e.getValue();
            String temp = Double.isNaN(s.lastTemperature) ? "-" : String.format(Locale.US, "%.2f", s.lastTemperature);
            String age = "acum " + (now - s.lastSeenMs) / 1000 + " s";
            System.out.printf("%-12s %8s   %-16s %d%n", e.getKey(), temp, age, s.alarms);
        }
    }
}