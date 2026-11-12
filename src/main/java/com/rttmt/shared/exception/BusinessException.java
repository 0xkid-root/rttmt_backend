package com.rttmt.shared.exception;

import org.springframework.http.HttpStatus;

public class BusinessException extends BaseException {

    public BusinessException(String message) {
        super(message, ErrorCode.BUSINESS_RULE_VIOLATION.getCode(), HttpStatus.UNPROCESSABLE_ENTITY);
    }

    public BusinessException(String errorCode, String message, HttpStatus status) {
        super(message, errorCode, status);
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message, errorCode.getCode(), errorCode.getHttpStatus());
    }
}

