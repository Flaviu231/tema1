package ssatr.device;

import java.util.Locale;
import java.util.concurrent.BlockingQueue;


public class SporadicAlarmTask implements Runnable {

    static final long MIN_INTERARRIVAL_MS = 5000;

    private final String deviceId;
    private final MqttConnection mqtt;
    private final BlockingQueue<Double> alarmEvents;
    private final PeriodicTelemetryTask periodic;

    public SporadicAlarmTask(String deviceId, MqttConnection mqtt, BlockingQueue<Double> alarmEvents,
                             PeriodicTelemetryTask periodic) {
        this.deviceId = deviceId;
        this.mqtt = mqtt;
        this.alarmEvents = alarmEvents;
        this.periodic = periodic;
    }

    @Override
    public void run() {
        long lastReleaseNs = 0;
        boolean everReleased = false;

        try {
            while (!Thread.currentThread().isInterrupted()) {
                double temperature = alarmEvents.take();
                long now = System.nanoTime();

                if (everReleased && now - lastReleaseNs < MIN_INTERARRIVAL_MS * 1_000_000L) {
                    long sinceMs = (now - lastReleaseNs) / 1_000_000;
                    System.out.println("[sporadic] alarmă respinsă: au trecut doar " + sinceMs
                            + " ms (minim " + MIN_INTERARRIVAL_MS + " ms)");
                    continue;
                }


                lastReleaseNs = now;
                everReleased = true;

                String msg = deviceId + ";" + System.currentTimeMillis() + ";"
                        + String.format(Locale.US, "%.2f", temperature) + ";"
                        + String.format(Locale.US, "%.2f", periodic.getThreshold());
                mqtt.publish(Config.alarmTopic(deviceId), msg);
                System.out.println("[sporadic] alarmă publicată: " + msg);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}