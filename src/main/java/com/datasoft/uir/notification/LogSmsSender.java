package com.datasoft.uir.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** UIR has no SMS company yet, so this only writes that an SMS would go out. Never the number or the text. */
@Component
class LogSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LogSmsSender.class);

    @Override
    public void send(String to, String text) {
        log.info("An SMS would be sent now");
    }
}
