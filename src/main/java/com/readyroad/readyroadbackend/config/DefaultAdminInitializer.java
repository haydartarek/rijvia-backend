package com.readyroad.readyroadbackend.config;

import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.enums.Role;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Default Admin User Initializer
 * 
 * Implements Feature Scenarios:
 * - Create default admin user if missing at startup
 * - Do not recreate default admin user if it already exists
 * 
 * Default Credentials:
 * - Username: admin
 * - Password: loaded from ADMIN_DEFAULT_PASSWORD environment variable
 * - Email: info@rijvia.be
 * - Role: ADMIN
 * 
 * @author ReadyRoad Team
 * @since 2026-02-04
 */
@Configuration
@Profile("!production-mirror & !local-cms")
@RequiredArgsConstructor
@Slf4j
public class DefaultAdminInitializer {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${readyroad.admin.default-password:${ADMIN_DEFAULT_PASSWORD:}}")
    private String defaultAdminPassword;

    @Bean
    public CommandLineRunner createDefaultAdmin() {
        return args -> {
            String adminUsername = "admin";

            // Bootstrap is create-only. Existing credentials and account state are authoritative.
            if (userRepository.existsByUsername(adminUsername)) {
                log.info("Default admin already exists; preserving credentials and account state");
                return;
            }

            String defaultPassword = defaultAdminPassword != null ? defaultAdminPassword.trim() : "";
            if (defaultPassword.isEmpty()) {
                log.error("❌ CRITICAL: readyroad.admin.default-password / ADMIN_DEFAULT_PASSWORD is not set!");
                log.error("❌ Set the configured admin password and restart");
                return;
            }

            String encodedPassword = passwordEncoder.encode(defaultPassword);

            // Create admin user if it doesn't exist at all
            User admin = new User();
            admin.setUsername(adminUsername);
            admin.setEmail("info@rijvia.be");
            admin.setFullName("System Administrator");
            admin.setPasswordHash(encodedPassword);
            admin.setRole(Role.ADMIN);
            admin.setIsActive(true);
            admin.setIsLocked(false);
            admin.setEmailVerified(true);

            userRepository.save(admin);

            log.info("╔════════════════════════════════════════════════════════════╗");
            log.info("║        ✅ DEFAULT ADMIN USER CREATED                      ║");
            log.info("╚════════════════════════════════════════════════════════════╝");
            log.info("   Username: {}", adminUsername);
            log.info("   Email: info@rijvia.be");
            log.info("   Role: ADMIN");
            log.info("");
            log.warn("⚠️  CRITICAL: Password set from configured admin password");
            log.warn("⚠️  Change this password immediately after first login!");
            log.info("");

            // Verify the admin user was created successfully
            if (!userRepository.existsByUsername(adminUsername)) {
                log.error("❌ Admin user creation failed — user not found after save!");
                throw new IllegalStateException("Admin user creation failed!");
            }
            userRepository.findByUsername(adminUsername).ifPresent(created -> {
                if (created.getRole() != Role.ADMIN) {
                    throw new IllegalStateException("Admin role not set correctly after creation!");
                }
            });
            log.info("✅ Admin user verification passed");
        };
    }
}
