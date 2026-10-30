package dev.sourceloop.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank(message = "question 不能为空")
        @Size(max = 2000, message = "question 过长")
        String question,

        Long conversationId,

        Integer topK) {
}
