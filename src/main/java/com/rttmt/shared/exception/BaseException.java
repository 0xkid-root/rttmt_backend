package com.rttmt.shared.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public abstract class BaseException extends RuntimeException {

    private final String errorCode;
    private final HttpStatus httpStatus;

    protected BaseException(String message, String errorCode, HttpStatus httpStatus) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    protected BaseException(String message, String errorCode, HttpStatus httpStatus, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    protected BaseException(ErrorCode errorCode) {
        this(errorCode.getDefaultMessage(), errorCode.getCode(), errorCode.getHttpStatus());
    }

    protected BaseException(ErrorCode errorCode, String customMessage) {
        this(customMessage, errorCode.getCode(), errorCode.getHttpStatus());
    }
}

