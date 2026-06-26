package com.company.be.controller;

import com.company.be.entity.User;
import com.company.be.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * DEV/ADMIN convenience: read access to the users table.
 * NOTE: currently public for local inspection — secure (admin-only) or
 * remove before any real deployment.
 */
@RestController
@RequestMapping("/api/users")
@Tag(name = "Users", description = "Read the records in the users table (dev/admin)")
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping
    @Operation(summary = "List all users (all records in the users table)")
    public List<User> all() {
        return userRepository.findAll();
    }

    @GetMapping("/count")
    @Operation(summary = "Number of users in the table")
    public long count() {
        return userRepository.count();
    }
}
