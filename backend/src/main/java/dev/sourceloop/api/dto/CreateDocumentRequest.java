package dev.sourceloop.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateDocumentRequest(
        @NotBlank(message = "title 不能为空")
        @Size(max = 500, message = "title 过长")
        String title,

        @Size(max = 2000, message = "url 过长")
        String url,

        @Size(max = 2000, message = "canonicalUrl 过长")
        String canonicalUrl,

        @NotBlank(message = "content 不能为空")
        String content,

        @NotBlank(message = "contentHash 不能为空")
        @Size(max = 128, message = "contentHash 过长")
        String contentHash,

        String sourceType,

        @Size(max = 16, message = "lang 过长")
        String lang,

        String fetchedAt) {
}
