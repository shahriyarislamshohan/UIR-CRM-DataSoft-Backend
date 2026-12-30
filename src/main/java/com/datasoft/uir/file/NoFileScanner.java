package com.datasoft.uir.file;

import org.springframework.stereotype.Component;

/** Checks nothing. Stands here until a virus scanner is chosen. */
@Component
class NoFileScanner implements FileScanner {

    @Override
    public void check(byte[] bytes) {
        // Nothing to do without a scanner.
    }
}
