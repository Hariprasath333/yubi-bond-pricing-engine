package com.yubi.bondengine.api.web;

import com.yubi.bondengine.api.service.BondNotFoundException;
import com.yubi.bondengine.core.pricing.PricingException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain errors to RFC 7807 problem responses. Bean-validation and malformed-JSON errors are
 * already rendered as problem details by Spring (spring.mvc.problemdetails.enabled=true).
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid input", e.getMessage());
    }

    @ExceptionHandler(PricingException.class)
    public ProblemDetail unprocessable(PricingException e) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Cannot price", e.getMessage());
    }

    @ExceptionHandler(BondNotFoundException.class)
    public ProblemDetail notFound(BondNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Not found", e.getMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail conflict(DuplicateKeyException e) {
        return problem(HttpStatus.CONFLICT, "Duplicate", "a bond with this id already exists");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        return pd;
    }
}
