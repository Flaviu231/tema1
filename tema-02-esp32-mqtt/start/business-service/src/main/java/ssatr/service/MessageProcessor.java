package ssatr.service;

import java.util.concurrent.BlockingQueue;


public class MessageProcessor implements Runnable {

    private final String kind;
    private final BlockingQueue<String> inbox;
    private final CsvStorage storage;
    private final Dashboard dashboard;

    public MessageProcessor(String kind, BlockingQueue<String> inbox, CsvStorage storage, Dashboard dashboard) {
        this.kind = kind;
        this.inbox = inbox;
        this.storage = storage;
        this.dashboard = dashboard;
    }

    @Override
    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            String message;
            try {
                message = inbox.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            try {
                process(message);
            } catch (Exception e) {

                System.out.println("[" + kind + "] mesaj invalid ignorat: \"" + message + "\" (" + e.getMessage() + ")");
            }
        }
    }

    private void process(String message) {
        String[] p = message.split(";", -1);


        int fields = kind.equals("alarm") ? 4 : 3;
        if (p.length != fields) {
            throw new IllegalArgumentException("se așteptau " + fields + " câmpuri, sunt " + p.length);
        }
        String deviceId = p[0];
        if (deviceId.isEmpty()) {
            throw new IllegalArgumentException("deviceId lipsește");
        }

        switch (kind) {
            case "telemetry": {
                double temperature = Double.parseDouble(p[2]);
                storage.append(kind, message);
                dashboard.onTelemetry(deviceId, temperature);
                break;
            }
            case "alarm": {
                double temperature = Double.parseDouble(p[2]);
                double threshold = Double.parseDouble(p[3]);
                storage.append(kind, message);
                dashboard.onAlarm(deviceId, temperature);
                System.out.println("!!! ALARMĂ " + deviceId + ": temperatura " + temperature
                        + " depășește pragul " + threshold);
                break;
            }
            case "status": {
                storage.append(kind, message);
                dashboard.onStatus(deviceId);
                System.out.println(">>> STATUS " + deviceId + ": " + p[2]);
                break;
            }
            default:
                throw new IllegalStateException("tip necunoscut: " + kind);
        }
    }
}