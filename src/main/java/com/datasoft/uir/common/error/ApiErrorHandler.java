package com.datasoft.uir.common.error;

import com.datasoft.uir.common.error.ApiError.FieldProblem;
import java.net.URI;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Makes the same answer for every error. Never sends stack traces, SQL or texts of Java errors. */
@RestControllerAdvice
public class ApiErrorHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    @ExceptionHandler
    ResponseEntity<ProblemDetail> expected(ApiException error) {
        ProblemDetail problem = problem(error.code(), error.getMessage(), List.of());
        problem.setTitle(error.title());
        return ResponseEntity.status(error.code().status()).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notLoggedIn(AuthenticationException error) {
        return answer(ErrorCode.NOT_LOGGED_IN, "Please log in to go on.", List.of());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notAllowed(AccessDeniedException error) {
        return answer(ErrorCode.FORBIDDEN, "You are not allowed to do this.", List.of());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> changedByOther(OptimisticLockingFailureException error) {
        return answer(ErrorCode.STALE_DATA, "Someone changed this first. Please load it again.", List.of());
    }

    /** Two changes waited for each other, and the database stopped one of them. Nothing of it is saved. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> stopped(PessimisticLockingFailureException error) {
        return answer(ErrorCode.STALE_DATA, "Someone changed this at the same moment. Please try again.", List.of());
    }

    /** Two requests at the same moment wrote the same name or email. The checks before could not see it. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> notUnique(DataIntegrityViolationException error) {
        boolean twice = error instanceof DuplicateKeyException
                || (error.getCause() instanceof ConstraintViolationException cause && cause.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE);
        return twice ? answer(ErrorCode.RULE_BROKEN, "This name or email is already used.", List.of()) : unexpected(error);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unexpected(Exception error) {
        log.error("Unexpected error", error);
        return answer(ErrorCode.SERVER_ERROR, "Please try again. If it happens again, tell your administrator.", List.of());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException error, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return invalid(error.getBindingResult().getAllErrors().stream()
                .map(problem -> new FieldProblem(
                        problem instanceof FieldError field ? field.getField() : problem.getObjectName(), text(problem)))
                .toList());
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException error, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return invalid(error.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(problem -> new FieldProblem(
                                problem instanceof FieldError field ? field.getField() : result.getMethodParameter().getParameterName(),
                                text(problem))))
                .toList());
    }

    /** All other errors that Spring finds before a controller runs. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception error, Object body, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        ErrorCode code = switch (HttpStatus.resolve(status.value())) {
            case NOT_FOUND -> ErrorCode.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> ErrorCode.METHOD_NOT_ALLOWED;
            case CONTENT_TOO_LARGE -> ErrorCode.FILE_TOO_LARGE;
            case UNSUPPORTED_MEDIA_TYPE, NOT_ACCEPTABLE -> ErrorCode.UNSUPPORTED_TYPE;
            case null, default -> status.is4xxClientError() ? ErrorCode.INVALID_INPUT : ErrorCode.SERVER_ERROR;
        };
        if (code == ErrorCode.SERVER_ERROR) {
            log.error("Unexpected error", error);
        }
        String detail = switch (code) {
            case NOT_FOUND -> "This page or item does not exist.";
            case INVALID_INPUT -> "UIR could not read the data that was sent.";
            case FILE_TOO_LARGE -> "Please choose a smaller file.";
            case SERVER_ERROR -> "Please try again. If it happens again, tell your administrator.";
            default -> "This address does not accept this request.";
        };
        return ResponseEntity.status(code.status()).headers(headers).body(problem(code, detail, List.of()));
    }

    private static ResponseEntity<Object> invalid(List<FieldProblem> fields) {
        return ResponseEntity.badRequest().body(problem(ErrorCode.INVALID_INPUT, "Some fields are not right.", fields));
    }

    private static ResponseEntity<ProblemDetail> answer(ErrorCode code, String detail, List<FieldProblem> fields) {
        return ResponseEntity.status(code.status()).body(problem(code, detail, fields));
    }

    /** The default text of a value with a wrong type is the text of the Java error. */
    private static String text(MessageSourceResolvable problem) {
        return problem instanceof FieldError field && field.isBindingFailure() ? "This value is not right." : problem.getDefaultMessage();
    }

    static ProblemDetail problem(ErrorCode code, String detail, List<FieldProblem> fields) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(code.title());
        problem.setProperty("code", code);
        problem.setProperty("fieldErrors", fields);
        return problem;
    }
}
