package com.devops.store.config;

import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    void skipsWhenDisabledOrPasswordsBlank() {
        DataSeeder disabled = new DataSeeder(
                userRepository, passwordEncoder, false,
                "admin@test.local", "AdminPass123!", "cust@test.local", "CustPass123!", "mod@test.local", ""
        );
        disabled.run(new DefaultApplicationArguments());
        verify(userRepository, never()).save(any());

        DataSeeder blank = new DataSeeder(
                userRepository, passwordEncoder, true,
                "admin@test.local", " ", "cust@test.local", "", "mod@test.local", ""
        );
        blank.run(new DefaultApplicationArguments());
        verify(userRepository, never()).save(any());
    }

    @Test
    void seedsMissingUsersOnly() {
        when(userRepository.existsByEmailIgnoreCase("admin@test.local")).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("cust@test.local")).thenReturn(true);
        when(passwordEncoder.encode("AdminPass123!")).thenReturn("encoded-admin");

        DataSeeder seeder = new DataSeeder(
                userRepository, passwordEncoder, true,
                "admin@test.local", "AdminPass123!", "cust@test.local", "CustPass123!", "mod@test.local", ""
        );
        seeder.run(new DefaultApplicationArguments());

        verify(userRepository, times(1)).save(any(User.class));
    }
}
