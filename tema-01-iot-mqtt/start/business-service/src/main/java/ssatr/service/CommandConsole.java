package ssatr.service;

import java.util.Scanner;



public class CommandConsole implements Runnable {

    private final MqttConnection mqtt;
    private final Dashboard dashboard;

    public CommandConsole(MqttConnection mqtt, Dashboard dashboard) {
        this.mqtt = mqtt;
        this.dashboard = dashboard;
    }

    @Override
    public void run() {
        Scanner scanner = new Scanner(System.in);
        printHelp();

        while (scanner.hasNextLine()) {
            String line = scanner.nextLine().trim();

            if (line.isEmpty()) {
                continue;
            } else if (line.equalsIgnoreCase("exit")) {
                break;
            } else if (line.equalsIgnoreCase("help")) {
                printHelp();
            } else if (line.equalsIgnoreCase("show")) {
                dashboard.print();
            } else {
                sendCommand(line);
            }
        }
    }

    private void sendCommand(String line) {
        String[] parts = line.split("\\s+", 2);
        if (parts.length < 2 || parts[1].isBlank()) {
            System.out.println("Format invalid. Exemplu: device-1 SET_INTERVAL 1000");
            return;
        }
        String deviceId = parts[0];
        String command = parts[1].trim();


        if (!deviceId.matches("[A-Za-z0-9_-]+")) {
            System.out.println("deviceId invalid: " + deviceId);
            return;
        }

        mqtt.publish(Config.commandTopic(deviceId), command);
        System.out.println("Trimis către " + deviceId + ": " + command);
    }

    private void printHelp() {
        System.out.println();
        System.out.println("Comenzi disponibile:");
        System.out.println("  show");
        System.out.println("  device-1 SET_INTERVAL 1000");
        System.out.println("  device-1 SET_THRESHOLD 28");
        System.out.println("  device-1 RESET");
        System.out.println("  device-1 STATUS");
        System.out.println("  help");
        System.out.println("  exit");
        System.out.println();
    }
}
