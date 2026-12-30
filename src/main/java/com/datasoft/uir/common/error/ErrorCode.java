package com.datasoft.uir.common.error;

import org.springframework.http.HttpStatus;

/** All values of "code" in an error answer (8.1). The page uses the code, people read title and detail. */
public enum ErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "Please check the form"),
    NOT_LOGGED_IN(HttpStatus.UNAUTHORIZED, "Please log in"),
    WRONG_LOGIN(HttpStatus.UNAUTHORIZED, "Please try again"),
    ACCOUNT_LOCKED(HttpStatus.FORBIDDEN, "This account is locked"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Not possible here"),
    ACTION_NOT_ALLOWED(HttpStatus.CONFLICT, "Action not allowed"),
    STALE_TICKET(HttpStatus.CONFLICT, "Someone changed this ticket"),
    STALE_DATA(HttpStatus.CONFLICT, "Someone changed this first"),
    TICKET_CLOSED(HttpStatus.CONFLICT, "This ticket is closed"),
    REOPEN_WINDOW_PASSED(HttpStatus.CONFLICT, "Too late to open again"),
    PRODUCT_HAS_TEAM(HttpStatus.CONFLICT, "Another team has this product"),
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "The file is too large"),
    UNSUPPORTED_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Wrong kind of data"),
    RULE_BROKEN(HttpStatus.UNPROCESSABLE_CONTENT, "Not possible"),
    PRODUCT_NOT_SUPPORTED(HttpStatus.UNPROCESSABLE_CONTENT, "Datasoft does not support this product"),
    CLIENT_NOT_READY(HttpStatus.UNPROCESSABLE_CONTENT, "The client is not ready"),
    DISPUTE_DECIDED(HttpStatus.UNPROCESSABLE_CONTENT, "This was already decided"),
    WRONG_CODE(HttpStatus.UNPROCESSABLE_CONTENT, "Wrong or old code"),
    LINK_EXPIRED(HttpStatus.UNPROCESSABLE_CONTENT, "This link has expired"),
    TOO_MANY_TRIES(HttpStatus.TOO_MANY_REQUESTS, "Too many tries"),
    SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong"),
    NOT_BUILT_YET(HttpStatus.NOT_IMPLEMENTED, "Not ready yet");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }
}
