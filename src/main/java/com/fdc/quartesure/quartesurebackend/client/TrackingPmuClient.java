package com.fdc.quartesure.quartesurebackend.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

@Component
@RequiredArgsConstructor
public class TrackingPmuClient {

    private static final String BASE_URL =
            "https://online.turfinfo.api.pmu.fr"
                    + "/rest/client/1/programme";

    private static final int CONNECT_TIMEOUT = 5000;
    private static final int READ_TIMEOUT = 10000;

    private final ObjectMapper objectMapper;

    public JsonNode getReunion(
            String date,
            String reunion
    ) throws IOException {

        String url = String.format(
                "%s/%s/%s?specialisation=INTERNET",
                BASE_URL,
                date,
                reunion
        );

        return getJson(url);
    }

    public JsonNode getRapportsDefinitifs(
            String date,
            String reunion,
            String course
    ) throws IOException {

        String url = String.format(
                "%s/%s/%s/%s/rapports-definitifs"
                        + "?specialisation=INTERNET"
                        + "&combinaisonEnTableau=true",
                BASE_URL,
                date,
                reunion,
                course
        );

        return getJson(url);
    }

    private JsonNode getJson(String url)
            throws IOException {

        HttpURLConnection connection =
                (HttpURLConnection) new URL(url)
                        .openConnection();

        try {

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            int status = connection.getResponseCode();

            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException(
                        "PMU HTTP " + status
                );
            }

            try (InputStream input =
                         connection.getInputStream()) {

                return objectMapper.readTree(input);
            }

        } finally {
            connection.disconnect();
        }
    }
}