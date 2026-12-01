package com.sepisac.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Mensaje individual dentro del historial de conversación del chatbot")
public class ChatbotMessageDTO {

    @Schema(description = "Rol del mensaje en la conversación", example = "user", allowableValues = {"user", "assistant"})
    private String role;

    @NotBlank(message = "El contenido del mensaje no puede estar vacío")
    @Size(max = 2000, message = "El contenido del historial no puede superar los 2000 caracteres")
    @Schema(description = "Texto del mensaje", example = "¿Qué proyectos están en proceso?")
    private String content;

    public ChatbotMessageDTO() {
    }

    public ChatbotMessageDTO(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
