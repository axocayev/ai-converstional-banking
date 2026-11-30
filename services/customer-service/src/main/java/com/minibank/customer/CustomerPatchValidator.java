package com.minibank.customer;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class CustomerPatchValidator implements ConstraintValidator<ValidCustomerPatch, UpdateCustomerRequest> {
    @Override
    public boolean isValid(UpdateCustomerRequest value, ConstraintValidatorContext context) {
        return value == null || value.firstName() != null || value.lastName() != null || value.email() != null || value.phone() != null;
    }
}
