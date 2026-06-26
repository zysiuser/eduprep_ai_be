package com.company.be.service;

import com.company.be.dto.LoginResponse;
import com.company.be.dto.UserResponse;

public interface GoogleAuthService {

    LoginResponse loginWithGoogle(String idToken);

    LoginResponse refresh(String refreshToken);

    void logout(String refreshToken);

    UserResponse getCurrentUser(String email);
}
