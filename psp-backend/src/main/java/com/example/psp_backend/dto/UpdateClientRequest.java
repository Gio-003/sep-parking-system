
package com.example.psp_backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateClientRequest(

        @NotBlank(message = "Client name is required")
        @Size(max = 150)
        String name,

        @NotBlank(message = "Contact email is required")
        @Email(message = "Invalid email format")
        String contactEmail,

        String successUrl,
        String failedUrl,
        String errorUrl

) {}
