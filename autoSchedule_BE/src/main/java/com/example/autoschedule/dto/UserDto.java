package com.example.autoschedule.dto;

import com.example.autoschedule.entity.User;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

public class UserDto {

    @Getter
    @Setter
    @NoArgsConstructor
    public static class SignupRequest {
        @NotBlank
        @Size(max = 50)
        private String name;

        @NotBlank
        @Email
        @Size(max = 100)
        @Pattern(regexp = "[\\x21-\\x7E]+")
        private String email;

        @NotBlank
        @Size(min = 8, max = 72)
        private String password;

        /** 이용약관·개인정보 처리방침 동의 */
        @NotNull(message = "이용약관과 개인정보 처리방침에 동의해 주세요.")
        @AssertTrue(message = "이용약관과 개인정보 처리방침에 동의해 주세요.")
        private Boolean agreed;
    }

    public record ResetRequest(@NotBlank @Email @Size(max = 100) String email) {}

    public record ResetConfirm(@NotBlank @Size(max = 100) String token, @NotBlank @Size(min = 8, max = 72) String password) {}

    public record VerifyEmail(@NotBlank @Size(max = 100) String token) {}

    public record PasswordChange(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record DeleteRequest(@NotBlank String password) {}

    @Getter
    @Setter
    @NoArgsConstructor
    public static class LoginRequest {
        @NotBlank
        @Email
        @Size(max = 100)
        @Pattern(regexp = "[\\x21-\\x7E]+") // 인쇄 가능한 ASCII 만: 악센트 변형 주소로 잠금을 피하지 못하게
        private String email;

        @NotBlank
        private String password;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Response {
        private Long id;
        private String name;
        private String email;
        private boolean emailVerified;

        public static Response from(User user) {
            return Response.builder()
                    .id(user.getId())
                    .name(user.getName())
                    .email(user.getEmail())
                    .emailVerified(user.getEmailVerifiedAt() != null)
                    .build();
        }
    }
}
