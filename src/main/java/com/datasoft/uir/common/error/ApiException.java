package com.datasoft.uir.common.error;

/** An expected error. The detail is shown to the user, so it must never hold names or data they may not see. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final String title;

    public ApiException(ErrorCode code, String detail) {
        this(code, code.title(), detail);
    }

    /** When the title needs a value, for example the minutes of a lock. */
    public ApiException(ErrorCode code, String title, String detail) {
        super(detail);
        this.code = code;
        this.title = title;
    }

    /** The path is in the API file, but its phase is not built yet. */
    public static ApiException notBuiltYet() {
        return new ApiException(ErrorCode.NOT_BUILT_YET, "This part of UIR is not built yet.");
    }

    public ErrorCode code() {
        return code;
    }

    public String title() {
        return title;
    }
}
