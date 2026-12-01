package com.sepisac.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sepisac.backend.exception.ChatbotServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GroqClient {

    private static final Logger log = LoggerFactory.getLogger(GroqClient.class);

    private final String apiKey;
    private final String apiUrl;
    private final String model;
    private final long timeoutMs;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public GroqClient(
            @Value("${groq.api.key:}") String apiKey,
            @Value("${groq.api.url:https://api.groq.com/openai/v1/chat/completions}") String apiUrl,
            @Value("${groq.api.model:openai/gpt-oss-20b}") String model,
            @Value("${groq.api.timeout-ms:20000}") long timeoutMs) {
        this(
                apiKey,
                apiUrl,
                model,
                timeoutMs,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.min(Math.max(timeoutMs, 1000L), 10000L)))
                        .build()
        );
    }

    GroqClient(String apiKey, String apiUrl, String model, long timeoutMs, HttpClient httpClient) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.apiUrl = (apiUrl != null && !apiUrl.isBlank())
                ? apiUrl.trim()
                : "https://api.groq.com/openai/v1/chat/completions";
        this.model = (model != null && !model.isBlank())
                ? model.trim()
                : "openai/gpt-oss-20b";
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : 20000L;
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
    }

    public String getModel() {
        return model;
    }

    public String chatCompletion(List<Map<String, String>> messages) {
        if (apiKey.isBlank()) {
            throw new ChatbotServiceException(
                    "El asistente con Groq no está configurado en el servidor (falta GROQ_API_KEY).",
                    HttpStatus.SERVICE_UNAVAILABLE
            );
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("messages", messages);
            payload.put("temperature", 0.1);
            payload.put("max_tokens", 1200);

            String requestBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int statusCode = response.statusCode();

            if (statusCode == 200) {
                return extractReplyContent(response.body());
            }
            if (statusCode == 401 || statusCode == 403) {
                log.warn("Groq API rechazó la autenticación (HTTP {}). Verifica la configuración de GROQ_API_KEY.", statusCode);
                throw new ChatbotServiceException(
                        "La clave API de Groq no es válida o fue rechazada.",
                        HttpStatus.SERVICE_UNAVAILABLE
                );
            }
            if (statusCode == 429) {
                log.warn("Groq API devolvió límite de tasa (HTTP 429).");
                throw new ChatbotServiceException(
                        "El asistente alcanzó temporalmente el límite de consultas de Groq. Intenta nuevamente en unos segundos.",
                        HttpStatus.TOO_MANY_REQUESTS
                );
            }

            log.error("Error inesperado de Groq API (HTTP {}): {}", statusCode, response.body());
            throw new ChatbotServiceException(
                    "No se pudo obtener respuesta del servicio de IA (Groq). Intenta nuevamente.",
                    HttpStatus.BAD_GATEWAY
            );
        } catch (ChatbotServiceException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Llamada a Groq API interrumpida: {}", ex.getMessage());
            throw new ChatbotServiceException(
                    "La consulta al asistente fue interrumpida. Intenta nuevamente.",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    ex
            );
        } catch (IOException ex) {
            log.error("Error de comunicación con Groq API: {}", ex.getMessage());
            throw new ChatbotServiceException(
                    "No se pudo conectar con el servicio de IA (Groq). Intenta nuevamente.",
                    HttpStatus.SERVICE_UNAVAILABLE,
                    ex
            );
        }
    }

    private String extractReplyContent(String responseBody) throws IOException {
        if (responseBody == null || responseBody.isBlank()) {
            throw new ChatbotServiceException(
                    "Groq devolvió una respuesta vacía.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        if (contentNode.isMissingNode() || contentNode.isNull()) {
            throw new ChatbotServiceException(
                    "La respuesta de Groq no contiene contenido válido.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        String reply = contentNode.asText("").trim();
        if (reply.isEmpty()) {
            throw new ChatbotServiceException(
                    "Groq devolvió una respuesta vacía.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        return reply;
    }
}
