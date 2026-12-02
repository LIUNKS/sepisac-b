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

    private static final int MAX_COMPLETION_TOKENS = 2048;
    private static final long MAX_RETRY_AFTER_MS = 4000L;

    private final String apiKey;
    private final String apiUrl;
    private final String model;
    private final String fallbackModel;
    private final long timeoutMs;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public GroqClient(
            @Value("${groq.api.key:}") String apiKey,
            @Value("${groq.api.url:https://api.groq.com/openai/v1/chat/completions}") String apiUrl,
            @Value("${groq.api.model:openai/gpt-oss-20b}") String model,
            @Value("${groq.api.fallback-model:openai/gpt-oss-120b}") String fallbackModel,
            @Value("${groq.api.timeout-ms:20000}") long timeoutMs) {
        this(
                apiKey,
                apiUrl,
                model,
                fallbackModel,
                timeoutMs,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.min(Math.max(timeoutMs, 1000L), 10000L)))
                        .build()
        );
    }

    GroqClient(String apiKey, String apiUrl, String model, long timeoutMs, HttpClient httpClient) {
        this(apiKey, apiUrl, model, "", timeoutMs, httpClient);
    }

    GroqClient(String apiKey, String apiUrl, String model, String fallbackModel, long timeoutMs, HttpClient httpClient) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.apiUrl = (apiUrl != null && !apiUrl.isBlank())
                ? apiUrl.trim()
                : "https://api.groq.com/openai/v1/chat/completions";
        this.model = (model != null && !model.isBlank())
                ? model.trim()
                : "openai/gpt-oss-20b";
        String trimmedFallback = fallbackModel != null ? fallbackModel.trim() : "";
        this.fallbackModel = trimmedFallback.equalsIgnoreCase(this.model) ? "" : trimmedFallback;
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
            HttpResponse<String> response = sendCompletionRequest(this.model, messages);
            int statusCode = response.statusCode();

            if (statusCode == 429 && !fallbackModel.isEmpty()) {
                log.warn("Modelo primario '{}' alcanzó límite HTTP 429 en Groq. Conmutando a modelo de respaldo '{}'.",
                        this.model, this.fallbackModel);
                response = sendCompletionRequest(this.fallbackModel, messages);
                statusCode = response.statusCode();
            }

            if (statusCode == 429) {
                long retryWaitMs = resolveRetryWaitMs(response);
                if (retryWaitMs > 0) {
                    log.info("Esperando {} ms según Retry-After de Groq antes de reintentar '{}'.", retryWaitMs, this.model);
                    Thread.sleep(retryWaitMs);
                    response = sendCompletionRequest(this.model, messages);
                    statusCode = response.statusCode();
                }
            }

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
                        "El asistente alcanzó temporalmente el límite de consultas por minuto. Espera unos segundos y pulsa Reintentar.",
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

    private HttpResponse<String> sendCompletionRequest(String targetModel, List<Map<String, String>> messages)
            throws IOException, InterruptedException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", targetModel);
        payload.put("messages", messages);
        payload.put("temperature", 0.1);
        payload.put("max_completion_tokens", MAX_COMPLETION_TOKENS);
        if (isReasoningModel(targetModel)) {
            payload.put("reasoning_effort", "low");
        }

        String requestBody = objectMapper.writeValueAsString(payload);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private boolean isReasoningModel(String targetModel) {
        if (targetModel == null) {
            return false;
        }
        String lower = targetModel.toLowerCase();
        return lower.startsWith("openai/gpt-oss") || lower.contains("deepseek-r1");
    }

    private long resolveRetryWaitMs(HttpResponse<String> response) {
        if (response == null || response.headers() == null) {
            return 0L;
        }
        return response.headers()
                .firstValue("retry-after")
                .map(raw -> {
                    try {
                        double seconds = Double.parseDouble(raw.trim().replace("s", ""));
                        long ms = Math.round(seconds * 1000.0);
                        return (ms > 0 && ms <= MAX_RETRY_AFTER_MS) ? ms : 0L;
                    } catch (NumberFormatException ignored) {
                        return 0L;
                    }
                })
                .orElse(0L);
    }

    private String extractReplyContent(String responseBody) throws IOException {
        if (responseBody == null || responseBody.isBlank()) {
            throw new ChatbotServiceException(
                    "Groq devolvió una respuesta vacía.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode choiceNode = root.path("choices").path(0);
        String finishReason = choiceNode.path("finish_reason").asText("");
        if ("length".equalsIgnoreCase(finishReason)) {
            log.warn("La respuesta de Groq alcanzó max_completion_tokens (finish_reason=length).");
        }
        JsonNode contentNode = choiceNode.path("message").path("content");
        if (contentNode.isMissingNode() || contentNode.isNull()) {
            throw new ChatbotServiceException(
                    "La respuesta de Groq no contiene contenido válido.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        String reply = sanitizeReplyText(contentNode.asText(""));
        if (reply.isEmpty()) {
            throw new ChatbotServiceException(
                    "Groq devolvió una respuesta vacía.",
                    HttpStatus.BAD_GATEWAY
            );
        }
        return reply;
    }

    private String sanitizeReplyText(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.replaceFirst("(?s)^\\s*<think>.*?</think>\\s*", "");
        cleaned = cleaned
                .replace('\u2011', '-')
                .replace('\u2010', '-')
                .replace('\u202F', ' ')
                .replace('\u00A0', ' ')
                .trim();
        return cleaned;
    }
}
