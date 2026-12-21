package com.devops.store.common;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handlesDomainAndSecurityExceptions() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/test");

        assertThat(handler.handleNotFound(new ResourceNotFoundException("missing"), req).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleBadRequest(new BadRequestException("bad"), req).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(handler.handleConflict(new ConflictException("dup"), req).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(handler.handleBadCredentials(new BadCredentialsException("bad creds"), req).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(handler.handleAccessDenied(new AccessDeniedException("denied"), req).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(handler.handleConcurrencyConflict(
                new org.springframework.dao.CannotAcquireLockException("deadlock"), req).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(handler.handleUnexpected(new RuntimeException("boom"), req).getStatusCode())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void handlesValidationErrorsWithFieldMap() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "registerRequest");
        binding.addError(new FieldError("registerRequest", "email", "Invalid email format"));

        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        when(ex.getBindingResult()).thenReturn(binding);

        var response = handler.handleValidation(ex, req);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().fieldErrors()).containsEntry("email", "Invalid email format");
    }
}
