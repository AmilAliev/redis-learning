package com.techie.springbootrediscache.exception;

public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(Long productId) {
        super("Cannot find product with id " + productId);
    }
}
