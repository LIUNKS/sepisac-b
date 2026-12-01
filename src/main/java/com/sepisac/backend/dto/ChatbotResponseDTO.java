package com.sepisac.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

@Schema(description = "Respuesta del asistente IA de SEPI S.A.C.")
public class ChatbotResponseDTO {

    @Schema(description = "Texto de respuesta generado exclusivamente con contexto de SEPI S.A.C.")
    private String reply;

    @Schema(description = "Modelo de Groq utilizado", example = "openai/gpt-oss-20b")
    private String model;

    @Schema(description = "Marca de tiempo de la respuesta")
    private OffsetDateTime timestamp;

    @Schema(description = "Módulos de SEPI S.A.C. incluidos en el contexto según el rol del usuario")
    private List<String> scopeModules;

    public ChatbotResponseDTO() {
    }

    public ChatbotResponseDTO(String reply, String model, OffsetDateTime timestamp, List<String> scopeModules) {
        this.reply = reply;
        this.model = model;
        this.timestamp = timestamp;
        this.scopeModules = scopeModules;
    }

    public String getReply() {
        return reply;
    }

    public void setReply(String reply) {
        this.reply = reply;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public OffsetDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(OffsetDateTime timestamp) {
        this.timestamp = timestamp;
    }

    public List<String> getScopeModules() {
        return scopeModules;
    }

    public void setScopeModules(List<String> scopeModules) {
        this.scopeModules = scopeModules;
    }
}
