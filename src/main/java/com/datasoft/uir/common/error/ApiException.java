package com.datasoft.uir.common.error;

/** An expected error. The detail is shown to the user, so it must never hold names or data they may not see. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    /** The path is in the API file, but its phase is not built yet. */
    public static ApiException notBuiltYet() {
        return new ApiException(ErrorCode.NOT_BUILT_YET, "This part of UIR is not built yet.");
    }

    public ErrorCode code() {
        return code;
    }
}
