package com.sepisac.backend.controller;

import com.sepisac.backend.dto.ChatbotRequestDTO;
import com.sepisac.backend.dto.ChatbotResponseDTO;
import com.sepisac.backend.dto.ErrorResponseDTO;
import com.sepisac.backend.security.UserPrincipal;
import com.sepisac.backend.service.ChatbotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/chatbot", "/api/chatbot"})
@Tag(name = "AI Chatbot", description = "Asistente virtual con Groq acotado exclusivamente a datos y operación de SEPI S.A.C.")
@SecurityRequirement(name = "bearerAuth")
@CrossOrigin(origins = "*", maxAge = 3600)
public class ChatbotController {

    private final ChatbotService chatbotService;

    @Autowired
    public ChatbotController(ChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    @PostMapping("/ask")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Consultar al asistente virtual de SEPI S.A.C.",
            description = "Responde preguntas sobre los datos de la empresa del usuario (según su rol) y el uso de la plataforma usando Groq."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Respuesta generada exitosamente",
                    content = @Content(schema = @Schema(implementation = ChatbotResponseDTO.class))),
            @ApiResponse(responseCode = "400", description = "Mensaje inválido o vacío",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "401", description = "Usuario no autenticado",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "429", description = "Límite de consultas de Groq alcanzado",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "503", description = "Servicio de Groq no configurado o no disponible",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    public ResponseEntity<ChatbotResponseDTO> ask(
            @Valid @RequestBody ChatbotRequestDTO request,
            @AuthenticationPrincipal UserPrincipal currentUser) {
        return ResponseEntity.ok(chatbotService.ask(request, currentUser));
    }
}
