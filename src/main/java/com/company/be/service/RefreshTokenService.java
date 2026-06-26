package com.company.be.service;

import com.company.be.entity.RefreshToken;
import com.company.be.entity.User;

public interface RefreshTokenService {

    RefreshToken create(User user);

    RefreshToken validate(String token);

    void revoke(String token);

    void revokeAllForUser(User user);
}
