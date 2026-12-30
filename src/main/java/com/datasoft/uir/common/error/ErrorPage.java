package com.datasoft.uir.common.error;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tomcat sends errors here that happen before Spring MVC, for example when the session cannot be read from the database. */
@Hidden
@RestController
class ErrorPage implements ErrorController {

    @RequestMapping("/error")
    ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
        ErrorCode code = switch (request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE)) {
            case Integer status when status == 404 -> ErrorCode.NOT_FOUND;
            case Integer status when status >= 400 && status < 500 -> ErrorCode.INVALID_INPUT;
            case null, default -> ErrorCode.SERVER_ERROR;
        };
        String detail = switch (code) {
            case NOT_FOUND -> "This page or item does not exist.";
            case INVALID_INPUT -> "UIR could not read the data that was sent.";
            default -> "Please try again. If it happens again, tell your administrator.";
        };
        return ResponseEntity.status(code.status()).body(ApiErrorHandler.problem(code, detail, List.of()));
    }
}
