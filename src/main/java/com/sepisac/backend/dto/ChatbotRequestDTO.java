package com.sepisac.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

@Schema(description = "Solicitud de consulta al asistente IA de SEPI S.A.C.")
public class ChatbotRequestDTO {

    @NotBlank(message = "El mensaje es obligatorio")
    @Size(max = 1000, message = "El mensaje no puede superar los 1000 caracteres")
    @Schema(description = "Pregunta o consulta sobre datos o uso de SEPI S.A.C.", example = "¿Cuántos proyectos están en proceso?")
    private String message;

    @Schema(description = "ID de empresa opcional (solo aplicable para SUPERADMIN)")
    private UUID companyId;

    @Schema(description = "Historial reciente de mensajes de la sesión (opcional)")
    private List<@Valid ChatbotMessageDTO> history;

    public ChatbotRequestDTO() {
    }

    public ChatbotRequestDTO(String message, UUID companyId, List<ChatbotMessageDTO> history) {
        this.message = message;
        this.companyId = companyId;
        this.history = history;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public void setCompanyId(UUID companyId) {
        this.companyId = companyId;
    }

    public List<ChatbotMessageDTO> getHistory() {
        return history;
    }

    public void setHistory(List<ChatbotMessageDTO> history) {
        this.history = history;
    }
}
