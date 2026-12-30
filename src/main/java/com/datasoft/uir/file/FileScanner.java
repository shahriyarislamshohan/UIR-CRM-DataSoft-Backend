package com.datasoft.uir.file;

/** For a virus scanner (11.2, point 8). The security team chooses one before UIR goes live. */
public interface FileScanner {

    /** Throws an ApiException when the file is not safe. */
    void check(byte[] bytes);
}
