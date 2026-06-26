package com.company.be.service.impl;

import com.company.be.entity.User;
import com.company.be.service.JwtService;
import com.company.be.util.JwtUtil;
import org.springframework.stereotype.Service;

@Service
public class JwtServiceImpl implements JwtService {

    private final JwtUtil jwtUtil;

    public JwtServiceImpl(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public String generateAccessToken(User user) {
        return jwtUtil.generateAccessToken(user);
    }

    @Override
    public boolean isValid(String token) {
        return jwtUtil.isTokenValid(token);
    }

    @Override
    public String getSubject(String token) {
        return jwtUtil.getSubject(token);
    }

    @Override
    public String getEmail(String token) {
        return jwtUtil.getEmail(token);
    }

    @Override
    public String getRole(String token) {
        return jwtUtil.getRole(token);
    }
}
