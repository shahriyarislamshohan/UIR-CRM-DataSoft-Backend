package com.datasoft.uir.notification;

public interface EmailSender {

    void send(String to, String subject, String html);
}
