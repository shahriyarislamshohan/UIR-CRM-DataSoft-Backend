package com.datasoft.uir.notification;

public interface SmsSender {

    void send(String to, String text);
}
