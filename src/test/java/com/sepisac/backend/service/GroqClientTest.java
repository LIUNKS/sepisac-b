package com.sepisac.backend.service;

import com.sepisac.backend.exception.ChatbotServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("GroqClient Unit Tests")
class GroqClientTest {

    @Test
    @DisplayName("Debe fallar con 503 cuando GROQ_API_KEY está vacía")
    void shouldThrowServiceUnavailableWhenApiKeyIsBlank() {
        HttpClient httpClient = mock(HttpClient.class);
        GroqClient client = new GroqClient("   ", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", 20000L, httpClient);

        assertThatThrownBy(() -> client.chatCompletion(List.of(Map.of("role", "user", "content", "Hola"))))
                .isInstanceOf(ChatbotServiceException.class)
                .satisfies(ex -> assertThat(((ChatbotServiceException) ex).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE))
                .hasMessageContaining("GROQ_API_KEY");
    }

    @Test
    @DisplayName("Debe enviar petición a Groq y extraer choices[0].message.content en respuesta 200")
    @SuppressWarnings("unchecked")
    void shouldParseReplyFromGroq200Response() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> httpResponse = mock(HttpResponse.class);
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn("""
                {
                  "id": "chatcmpl-123",
                  "choices": [
                    {
                      "index": 0,
                      "message": {
                        "role": "assistant",
                        "content": "  Actualmente tienes 2 proyectos en proceso en SEPI S.A.C.  "
                      }
                    }
                  ]
                }
                """);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        GroqClient client = new GroqClient("gsk_test_key", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", 20000L, httpClient);
        String reply = client.chatCompletion(List.of(
                Map.of("role", "system", "content", "Eres el asistente de SEPI S.A.C."),
                Map.of("role", "user", "content", "¿Cuántos proyectos hay?")
        ));

        assertThat(reply).isEqualTo("Actualmente tienes 2 proyectos en proceso en SEPI S.A.C.");
    }

    @Test
    @DisplayName("Debe mapear HTTP 429 de Groq a ChatbotServiceException con TOO_MANY_REQUESTS")
    @SuppressWarnings("unchecked")
    void shouldMap429ToTooManyRequests() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> httpResponse = mock(HttpResponse.class);
        when(httpResponse.statusCode()).thenReturn(429);
        when(httpResponse.body()).thenReturn("{\"error\":{\"message\":\"Rate limit exceeded\"}}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        GroqClient client = new GroqClient("gsk_test_key", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", 20000L, httpClient);

        assertThatThrownBy(() -> client.chatCompletion(List.of(Map.of("role", "user", "content", "Hola"))))
                .isInstanceOf(ChatbotServiceException.class)
                .satisfies(ex -> assertThat(((ChatbotServiceException) ex).getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    @Test
    @DisplayName("Debe mapear HTTP 401 de Groq a ChatbotServiceException con SERVICE_UNAVAILABLE")
    @SuppressWarnings("unchecked")
    void shouldMap401ToServiceUnavailableWithoutLeakingKey() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> httpResponse = mock(HttpResponse.class);
        when(httpResponse.statusCode()).thenReturn(401);
        when(httpResponse.body()).thenReturn("{\"error\":{\"message\":\"Invalid API Key\"}}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        GroqClient client = new GroqClient("gsk_secret_123", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile", 20000L, httpClient);

        assertThatThrownBy(() -> client.chatCompletion(List.of(Map.of("role", "user", "content", "Hola"))))
                .isInstanceOf(ChatbotServiceException.class)
                .satisfies(ex -> {
                    assertThat(((ChatbotServiceException) ex).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ex.getMessage()).doesNotContain("gsk_secret_123");
                });
    }

    @Test
    @DisplayName("Debe conmutar automáticamente al modelo de respaldo cuando el primario responde HTTP 429")
    @SuppressWarnings("unchecked")
    void shouldFallbackToSecondaryModelWhenPrimaryReturns429() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> rateLimitedResponse = mock(HttpResponse.class);
        HttpResponse<String> fallbackOkResponse = mock(HttpResponse.class);

        when(rateLimitedResponse.statusCode()).thenReturn(429);
        when(fallbackOkResponse.statusCode()).thenReturn(200);
        when(fallbackOkResponse.body()).thenReturn("""
                {
                  "choices": [
                    {
                      "index": 0,
                      "finish_reason": "stop",
                      "message": {
                        "role": "assistant",
                        "content": "PRJ\u20112026\u2011006 | PEN\u202F9\u202F398,75"
                      }
                    }
                  ]
                }
                """);

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(rateLimitedResponse, fallbackOkResponse);

        GroqClient client = new GroqClient(
                "gsk_test_key",
                "https://api.groq.com/openai/v1/chat/completions",
                "openai/gpt-oss-20b",
                "openai/gpt-oss-120b",
                20000L,
                httpClient
        );

        String reply = client.chatCompletion(List.of(Map.of("role", "user", "content", "¿Qué proyectos están en proceso?")));
        assertThat(reply).isEqualTo("PRJ-2026-006 | PEN 9 398,75");
    }
}
