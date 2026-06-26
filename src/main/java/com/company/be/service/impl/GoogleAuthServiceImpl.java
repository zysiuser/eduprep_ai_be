package com.company.be.service.impl;

import com.company.be.dto.LoginResponse;
import com.company.be.dto.UserResponse;
import com.company.be.entity.RefreshToken;
import com.company.be.entity.Role;
import com.company.be.entity.Status;
import com.company.be.entity.User;
import com.company.be.exception.ResourceNotFoundException;
import com.company.be.repository.UserRepository;
import com.company.be.service.GoogleAuthService;
import com.company.be.service.JwtService;
import com.company.be.service.RefreshTokenService;
import com.company.be.util.GoogleTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GoogleAuthServiceImpl implements GoogleAuthService {

    private final GoogleTokenVerifier googleTokenVerifier;
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public GoogleAuthServiceImpl(GoogleTokenVerifier googleTokenVerifier,
                                 UserRepository userRepository,
                                 JwtService jwtService,
                                 RefreshTokenService refreshTokenService) {
        this.googleTokenVerifier = googleTokenVerifier;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Override
    @Transactional
    public LoginResponse loginWithGoogle(String idToken) {
        GoogleIdToken.Payload payload = googleTokenVerifier.verify(idToken);

        String email = payload.getEmail();
        String googleId = payload.getSubject();
        String name = (String) payload.get("name");
        String picture = (String) payload.get("picture");

        User user = userRepository.findByEmail(email).orElseGet(() -> {
            User created = new User();
            created.setEmail(email);
            created.setGoogleId(googleId);
            created.setName(name);
            created.setProfilePicture(picture);
            created.setRole(Role.USER);
            created.setStatus(Status.ACTIVE);
            created.setCreatedBy("google-oauth");
            return userRepository.save(created);
        });

        // Backfill googleId for pre-existing accounts created another way.
        if (user.getGoogleId() == null) {
            user.setGoogleId(googleId);
            user.setUpdatedBy("google-oauth");
            user = userRepository.save(user);
        }

        String accessToken = jwtService.generateAccessToken(user);
        RefreshToken refreshToken = refreshTokenService.create(user);

        return new LoginResponse(accessToken, refreshToken.getToken(), UserResponse.from(user));
    }

    @Override
    @Transactional
    public LoginResponse refresh(String refreshTokenValue) {
        RefreshToken refreshToken = refreshTokenService.validate(refreshTokenValue);
        User user = refreshToken.getUser();
        String accessToken = jwtService.generateAccessToken(user);
        return new LoginResponse(accessToken, refreshToken.getToken(), UserResponse.from(user));
    }

    @Override
    public void logout(String refreshTokenValue) {
        refreshTokenService.revoke(refreshTokenValue);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + email));
        return UserResponse.from(user);
    }
}
