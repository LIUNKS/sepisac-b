package com.sepisac.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sepisac.backend.dto.ChatbotRequestDTO;
import com.sepisac.backend.dto.ChatbotResponseDTO;
import com.sepisac.backend.exception.ChatbotServiceException;
import com.sepisac.backend.exception.GlobalExceptionHandler;
import com.sepisac.backend.service.ChatbotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChatbotController Web Layer Unit Tests")
class ChatbotControllerTest {

    private MockMvc mockMvc;

    @Mock
    private ChatbotService chatbotService;

    @InjectMocks
    private ChatbotController chatbotController;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());

        mockMvc = MockMvcBuilders.standaloneSetup(chatbotController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/chatbot/ask - Éxito 200 retorna respuesta del asistente")
    void shouldReturn200WithChatbotReply() throws Exception {
        ChatbotResponseDTO response = new ChatbotResponseDTO(
                "Tienes 3 proyectos activos en SEPI S.A.C.",
                "llama-3.3-70b-versatile",
                OffsetDateTime.now(),
                List.of("PROYECTOS", "FACTURACION")
        );
        when(chatbotService.ask(any(ChatbotRequestDTO.class), any())).thenReturn(response);

        ChatbotRequestDTO request = new ChatbotRequestDTO();
        request.setMessage("¿Cuántos proyectos activos hay?");

        mockMvc.perform(post("/api/v1/chatbot/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", is("Tienes 3 proyectos activos en SEPI S.A.C.")))
                .andExpect(jsonPath("$.model", is("llama-3.3-70b-versatile")))
                .andExpect(jsonPath("$.scopeModules", hasSize(2)));
    }

    @Test
    @DisplayName("POST /api/v1/chatbot/ask - Falla 400 cuando el mensaje está vacío")
    void shouldReturn400WhenMessageIsBlank() throws Exception {
        ChatbotRequestDTO request = new ChatbotRequestDTO();
        request.setMessage("   ");

        mockMvc.perform(post("/api/v1/chatbot/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/v1/chatbot/ask - Retorna 503 cuando Groq no está configurado o falla")
    void shouldReturn503WhenChatbotServiceUnavailable() throws Exception {
        when(chatbotService.ask(any(ChatbotRequestDTO.class), any()))
                .thenThrow(new ChatbotServiceException("El asistente con Groq no está configurado en el servidor (falta GROQ_API_KEY).", HttpStatus.SERVICE_UNAVAILABLE));

        ChatbotRequestDTO request = new ChatbotRequestDTO();
        request.setMessage("¿Cuántos proyectos hay?");

        mockMvc.perform(post("/api/v1/chatbot/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status", is(503)))
                .andExpect(jsonPath("$.message").value("El asistente con Groq no está configurado en el servidor (falta GROQ_API_KEY)."));
    }
}
