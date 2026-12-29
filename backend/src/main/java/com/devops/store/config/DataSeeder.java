package com.devops.store.config;

import com.devops.store.auth.Role;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;
    private final String adminEmail;
    private final String adminPassword;
    private final String customerEmail;
    private final String customerPassword;
    private final String moderatorEmail;
    private final String moderatorPassword;

    public DataSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.seed.enabled:true}") boolean enabled,
            @Value("${app.seed.admin-email:admin@devopsstore.local}") String adminEmail,
            @Value("${app.seed.admin-password:}") String adminPassword,
            @Value("${app.seed.customer-email:customer@devopsstore.local}") String customerEmail,
            @Value("${app.seed.customer-password:}") String customerPassword,
            @Value("${app.seed.moderator-email:moderator@devopsstore.local}") String moderatorEmail,
            @Value("${app.seed.moderator-password:}") String moderatorPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.customerEmail = customerEmail;
        this.customerPassword = customerPassword;
        this.moderatorEmail = moderatorEmail;
        this.moderatorPassword = moderatorPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        seedUserIfAbsent(adminEmail, "Store Administrator", adminPassword, Role.ADMIN);
        seedUserIfAbsent(customerEmail, "Demo Customer", customerPassword, Role.CUSTOMER);
        seedUserIfAbsent(moderatorEmail, "Demo Moderator", moderatorPassword, Role.MODERATOR);
    }

    private void seedUserIfAbsent(String email, String fullName, String rawPassword, Role role) {
        if (rawPassword == null || rawPassword.isBlank()) {
            return;
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        User user = new User();
        user.setEmail(email.trim().toLowerCase());
        user.setFullName(fullName);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole(role);
        userRepository.save(user);
        log.info("Seeded {} demo user: {}", role, user.getEmail());
    }
}
