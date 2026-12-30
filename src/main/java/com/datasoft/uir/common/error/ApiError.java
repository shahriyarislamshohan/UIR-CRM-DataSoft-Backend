package com.datasoft.uir.common.error;

import java.util.List;

/** The shape of every error answer (8.1). Used to describe it in the API file. */
public record ApiError(String type, String title, int status, ErrorCode code, String detail, List<FieldProblem> fieldErrors) {

    public record FieldProblem(String field, String message) {
    }
}
