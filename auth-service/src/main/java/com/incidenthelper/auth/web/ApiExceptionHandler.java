package com.incidenthelper.auth.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Same answer for an unknown user, a wrong password and a disabled account. */
    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail authenticationFailed(AuthenticationException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid username or password");
    }

    /** The credentials could not be checked at all, for example because the database is down. */
    @ExceptionHandler(InternalAuthenticationServiceException.class)
    ProblemDetail authenticationUnavailable(InternalAuthenticationServiceException e) {
        log.error("Could not check credentials", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Authentication is unavailable");
    }
}
