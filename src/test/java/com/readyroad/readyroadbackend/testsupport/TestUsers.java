package com.readyroad.readyroadbackend.testsupport;

import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.enums.Role;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;

import java.util.UUID;

/** PostgreSQL enforces the user foreign keys, so test data needs a real user. */
public final class TestUsers {

    private TestUsers() {
    }

    public static Long create(UserRepository users) {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@test.local");
        user.setFullName(name);
        user.setPasswordHash("integration-test-password-hash");
        user.setRole(Role.USER);
        user.setIsActive(true);
        user.setIsLocked(false);
        user.setPreferredLanguage("en");
        return users.saveAndFlush(user).getId();
    }
}
