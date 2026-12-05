package com.controllers.user;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = {RestaurantController.class, RestaurantManagementController.class,
    MenuManagementController.class})
public class CatalogErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail requestError(ResponseStatusException ex) {
        return ex.getBody();
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This record already exists or was recently changed.");
    }
}
