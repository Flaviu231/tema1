#include "config.h"
#include "connection.h"

#include <Arduino.h>
#include <freertos/FreeRTOS.h>
#include <freertos/task.h>
#include <freertos/queue.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <stdint.h>

// CONFIGURARE TASKURI SI COZI

#define ALARM_QUEUE_LENGTH 10
#define COMMAND_QUEUE_LENGTH 10

// Evenimentul transmis de taskul periodic catre cel sporadic.
struct AlarmEvent {
    float temperature;
    float threshold;
};

// Elementul transmis de clientul MQTT catre taskul aperiodic.
struct CommandEvent {
    char text[COMMAND_MAX_LEN];
};


QueueHandle_t alarmQueue = NULL;
QueueHandle_t commandQueue = NULL;


volatile uint32_t currentPeriodMs = PERIOD_MS_INITIAL;
volatile float currentThreshold = THRESHOLD_INITIAL;



float read_temperature(void) {
    return temperatureRead();
}



void publish_status(const char* message) {
    char payload[160];

    snprintf(
        payload,
        sizeof(payload),
        "%s;%lld;%s",
        DEVICE_ID,
        (long long)epoch_ms(),
        message
    );

    mqtt_publish("status", payload);
}

// TODO 1 - TASK PERIODIC

void periodic_task(void* parameter) {
    (void)parameter;

    Serial.println("[periodic] task pornit");

    TickType_t lastWakeTime = xTaskGetTickCount();
    uint32_t previousPeriod = currentPeriodMs;

    while (true) {

        uint32_t period = currentPeriodMs;
        float threshold = currentThreshold;

        
        if (period != previousPeriod) {
            lastWakeTime = xTaskGetTickCount();
            previousPeriod = period;

            Serial.printf(
                "[periodic] perioada noua: %lu ms\n",
                (unsigned long)period
            );
        }

        
        float temperature = read_temperature();

        
        char payload[128];

        snprintf(
            payload,
            sizeof(payload),
            "%s;%lld;%.2f",
            DEVICE_ID,
            (long long)epoch_ms(),
            temperature
        );

        // Publicam telemetria.
        mqtt_publish("telemetry", payload);

        Serial.printf(
            "[periodic] temperatura: %.2f C, prag: %.2f C\n",
            temperature,
            threshold
        );

        // Daca temperatura depaseste pragul, trimitem evenimentul
        // in coada de alarme fara sa asteptam eliberarea cozii.
        if (temperature > threshold) {

            AlarmEvent event;

            event.temperature = temperature;
            event.threshold = threshold;

            if (xQueueSend(alarmQueue, &event, 0) != pdPASS) {
                Serial.println("[periodic] coada de alarme este plina");
            } else {
                Serial.println("[periodic] alarma trimisa in coada");
            }
        }

        // Asteptare absoluta: mentine grila periodica fara deriva.
        TickType_t periodTicks = pdMS_TO_TICKS(period);

        if (periodTicks == 0) {
            periodTicks = 1;
        }

        xTaskDelayUntil(&lastWakeTime, periodTicks);
    }
}


// TODO 2 - TASK SPORADIC

void sporadic_task(void* parameter) {
    (void)parameter;

    Serial.println("[sporadic] task pornit");

    bool hasPublishedAlarm = false;
    uint32_t lastAlarmTime = 0;

    while (true) {

        AlarmEvent event;

        // Asteptam un eveniment in coada.
        if (xQueueReceive(alarmQueue, &event, portMAX_DELAY) == pdPASS) {

            uint32_t now = millis();

            // Verificam intervalul minim dintre alarmele publicate.
            if (hasPublishedAlarm &&
                (uint32_t)(now - lastAlarmTime) < MIN_INTERARRIVAL_MS) {

                Serial.printf(
                    "[sporadic] alarma RESPINSA: au trecut doar %lu ms\n",
                    (unsigned long)(now - lastAlarmTime)
                );

                continue;
            }

            // Mesajul de alarma.
            char payload[128];

            snprintf(
                payload,
                sizeof(payload),
                "%s;%lld;%.2f;%.2f",
                DEVICE_ID,
                (long long)epoch_ms(),
                event.temperature,
                event.threshold
            );

            // Publicam alarma.
            if (mqtt_publish("alarm", payload)) {

                lastAlarmTime = millis();
                hasPublishedAlarm = true;

                Serial.printf(
                    "[sporadic] alarma PUBLICATA: temperatura %.2f C, prag %.2f C\n",
                    event.temperature,
                    event.threshold
                );

            } else {
                Serial.println("[sporadic] publicarea alarmei a esuat");
            }
        }
    }
}


// TODO 3 - PRIMIRE COMENZI

void command_received(const char* text) {

    Serial.printf("[mqtt] comanda primita: %s\n", text);

    CommandEvent event;

    // Copiem textul in structura cozii.
    strncpy(event.text, text, COMMAND_MAX_LEN - 1);
    event.text[COMMAND_MAX_LEN - 1] = '\0';

    if (xQueueSend(commandQueue, &event, 0) != pdPASS) {
        Serial.println("[command] coada de comenzi este plina");
    }
}


// TODO 3 - TASK APERIODIC


void aperiodic_task(void* parameter) {
    (void)parameter;

    Serial.println("[aperiodic] task pornit");

    while (true) {

        CommandEvent event;

        // Asteptam o comanda.
        if (xQueueReceive(commandQueue, &event, portMAX_DELAY) == pdPASS) {

            char command[20] = "";
            char argument[COMMAND_MAX_LEN] = "";
            char extra;

            int fields = sscanf(
                event.text,
                "%19s %63s %c",
                command,
                argument,
                &extra
            );

         

            if (fields == 2 && strcmp(command, "SET_INTERVAL") == 0) {

                char* end;
                unsigned long value = strtoul(argument, &end, 10);

                if (end == argument || *end != '\0' ||
                    value == 0 || value > UINT32_MAX) {

                    publish_status("ERROR invalid interval");

                    Serial.println("[aperiodic] interval invalid");

                } else {

                    currentPeriodMs = (uint32_t)value;

                    char response[100];

                    snprintf(
                        response,
                        sizeof(response),
                        "OK SET_INTERVAL %lu",
                        value
                    );

                    publish_status(response);

                    Serial.printf(
                        "[aperiodic] perioada schimbata la %lu ms\n",
                        value
                    );
                }
            }


            else if (fields == 2 &&
                     strcmp(command, "SET_THRESHOLD") == 0) {

                char* end;
                float value = strtof(argument, &end);

                if (end == argument || *end != '\0' || !isfinite(value)) {

                    publish_status("ERROR invalid threshold");

                    Serial.println("[aperiodic] prag invalid");

                } else {

                    currentThreshold = value;

                    char response[100];

                    snprintf(
                        response,
                        sizeof(response),
                        "OK SET_THRESHOLD %.2f",
                        value
                    );

                    publish_status(response);

                    Serial.printf(
                        "[aperiodic] prag schimbat la %.2f C\n",
                        value
                    );
                }
            }


            else if (fields == 1 &&
         strcmp(command, "RESET") == 0) {

    currentPeriodMs = PERIOD_MS_INITIAL;
    currentThreshold = THRESHOLD_INITIAL;

    Serial.printf("[DEBUG RESET] prag initial din config: %.2f\n", THRESHOLD_INITIAL);
    Serial.printf("[DEBUG RESET] prag curent dupa reset: %.2f\n", (float)currentThreshold);

    char mesaj[100];

    snprintf(mesaj, sizeof(mesaj),
             "OK RESET interval=%lu prag=%.2f",
             (unsigned long)currentPeriodMs,
             (float)currentThreshold);

    publish_status(mesaj);

    Serial.println("[aperiodic] valorile initiale au fost restaurate");
}


            else if (fields == 1 &&
                     strcmp(command, "STATUS") == 0) {

                char response[120];

                snprintf(
                    response,
                    sizeof(response),
                    "OK STATUS interval=%lu threshold=%.2f",
                    (unsigned long)currentPeriodMs,
                    (double)currentThreshold
                );

                publish_status(response);

                Serial.println("[aperiodic] status publicat");
            }


            else {

                publish_status("ERROR unknown command");

                Serial.printf(
                    "[aperiodic] comanda invalida: %s\n",
                    event.text
                );
            }
        }
    }
}


void setup() {

    Serial.begin(115200);
    

    uint32_t t = millis();

    while (!Serial && millis() - t < 3000) {
        delay(10);
    }

    delay(200);

    Serial.println();

    Serial.printf(
        "=== tema 02: STUDENT %s, DEVICE_ID %s ===\n",
        STUDENT,
        DEVICE_ID
    );

    // Conectare Wi-Fi si sincronizare timp.
    wifi_connect();
    time_sync();

    alarmQueue = xQueueCreate(
        ALARM_QUEUE_LENGTH,
        sizeof(AlarmEvent)
    );

    commandQueue = xQueueCreate(
        COMMAND_QUEUE_LENGTH,
        sizeof(CommandEvent)
    );

    if (alarmQueue == NULL || commandQueue == NULL) {

        Serial.println("[setup] eroare la crearea cozilor");

        while (true) {
            delay(1000);
        }
    }

    Serial.println("[setup] cozile au fost create");


    // Pornim clientul MQTT dupa crearea cozilor.
    mqtt_start();


    BaseType_t periodicCreated = xTaskCreate(
        periodic_task,
        "PeriodicTask",
        4096,
        NULL,
        3,
        NULL
    );

    BaseType_t sporadicCreated = xTaskCreate(
        sporadic_task,
        "SporadicTask",
        4096,
        NULL,
        4,
        NULL
    );

    BaseType_t aperiodicCreated = xTaskCreate(
        aperiodic_task,
        "AperiodicTask",
        4096,
        NULL,
        3,
        NULL
    );

    if (periodicCreated != pdPASS ||
        sporadicCreated != pdPASS ||
        aperiodicCreated != pdPASS) {

        Serial.println("[setup] eroare la pornirea taskurilor");

        while (true) {
            delay(1000);
        }
    }

    Serial.println("[setup] toate cele trei taskuri au pornit");
}


void loop() {
    delay(1000);
}