package ssatr.device;

import java.util.Locale;
import java.util.concurrent.BlockingQueue;


public class AperiodicCommandTask implements Runnable {

    private final String deviceId;
    private final TemperatureSensor sensor;
    private final MqttConnection mqtt;
    private final BlockingQueue<String> commands;
    private final PeriodicTelemetryTask periodic;

    public AperiodicCommandTask(String deviceId, TemperatureSensor sensor, MqttConnection mqtt,
                                BlockingQueue<String> commands, PeriodicTelemetryTask periodic) {
        this.deviceId = deviceId;
        this.sensor = sensor;
        this.mqtt = mqtt;
        this.commands = commands;
        this.periodic = periodic;
    }

    @Override
    public void run() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                String command = commands.take();
                String reply;
                try {
                    reply = execute(command.trim());
                } catch (Exception e) {
                    reply = "ERROR " + e.getMessage();
                }
                publishStatus(reply);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }


    private String execute(String command) {
        String[] parts = command.split("\\s+");
        String name = parts[0].toUpperCase();

        switch (name) {
            case "SET_INTERVAL": {
                if (parts.length != 2) return "ERROR SET_INTERVAL cere un parametru";
                long ms;
                try {
                    ms = Long.parseLong(parts[1]);
                } catch (NumberFormatException e) {
                    return "ERROR parametru invalid: " + parts[1];
                }
                if (ms <= 0) return "ERROR intervalul trebuie sa fie pozitiv";
                periodic.setPeriodMs(ms);
                return "OK SET_INTERVAL " + ms;
            }
            case "SET_THRESHOLD": {
                if (parts.length != 2) return "ERROR SET_THRESHOLD cere un parametru";
                double value;
                try {
                    value = Double.parseDouble(parts[1]);
                } catch (NumberFormatException e) {
                    return "ERROR parametru invalid: " + parts[1];
                }
                if (!Double.isFinite(value)) return "ERROR valoare invalida: " + parts[1];
                periodic.setThreshold(value);
                return "OK SET_THRESHOLD " + String.format(Locale.US, "%.2f", value);
            }
            case "RESET":
                sensor.reset();
                return "OK RESET";
            case "STATUS":
                return "OK STATUS interval=" + periodic.getPeriodMs()
                        + " prag=" + String.format(Locale.US, "%.2f", periodic.getThreshold());
            default:
                return "ERROR comanda necunoscuta: " + name;
        }
    }

    private void publishStatus(String text) {
        String safe = text.replace(';', ',');
        String msg = deviceId + ";" + System.currentTimeMillis() + ";" + safe;
        mqtt.publish(Config.statusTopic(deviceId), msg);
        System.out.println("[aperiodic] " + msg);
    }
}