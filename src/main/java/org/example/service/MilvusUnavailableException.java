package org.example.service;

public class MilvusUnavailableException extends RuntimeException {

    public MilvusUnavailableException(String message) {
        super(message);
    }
}
