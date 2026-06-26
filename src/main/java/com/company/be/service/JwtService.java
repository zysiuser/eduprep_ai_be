package com.company.be.service;

import com.company.be.entity.User;

public interface JwtService {

    String generateAccessToken(User user);

    boolean isValid(String token);

    String getSubject(String token);

    String getEmail(String token);

    String getRole(String token);
}
