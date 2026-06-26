package com.company.be.controller;

import com.company.be.dto.GoogleLoginRequest;
import com.company.be.dto.LoginResponse;
import com.company.be.dto.RefreshTokenRequest;
import com.company.be.dto.UserResponse;
import com.company.be.service.GoogleAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "Google Sign-In + JWT authentication APIs")
public class AuthController {

    private final GoogleAuthService googleAuthService;

    public AuthController(GoogleAuthService googleAuthService) {
        this.googleAuthService = googleAuthService;
    }

    @PostMapping("/google")
    @Operation(summary = "Login with Google",
            description = "Verifies the Google ID token, creates the user if it does not exist, and returns a JWT access token + refresh token.")
    public ResponseEntity<LoginResponse> googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok(googleAuthService.loginWithGoogle(request.getIdToken()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh access token",
            description = "Exchanges a valid refresh token for a new JWT access token.")
    public ResponseEntity<LoginResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(googleAuthService.refresh(request.getRefreshToken()));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current user",
            description = "Returns the authenticated user's profile.",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<UserResponse> currentUser(Authentication authentication) {
        return ResponseEntity.ok(googleAuthService.getCurrentUser(authentication.getName()));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout",
            description = "Revokes the provided refresh token.",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<Map<String, String>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        googleAuthService.logout(request.getRefreshToken());
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }
}
