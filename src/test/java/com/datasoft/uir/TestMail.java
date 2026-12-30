package com.datasoft.uir;

import com.datasoft.uir.notification.EmailSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps the emails of a test. Nothing is sent. */
public class TestMail implements EmailSender {

    public record Mail(String to, String subject, String html) {
    }

    private final List<Mail> all = new CopyOnWriteArrayList<>();
    private volatile boolean broken;
    private volatile String brokenAddress;
    private volatile Runnable before;

    @Override
    public void send(String to, String subject, String html) {
        Runnable first = before;
        before = null;
        if (first != null) {
            first.run();
        }
        if (broken || to.equals(brokenAddress)) {
            throw new IllegalStateException("The mail server does not answer: " + html);
        }
        all.add(new Mail(to, subject, html));
    }

    public List<Mail> to(String address) {
        return all.stream().filter(mail -> mail.to().equals(address)).toList();
    }

    /** Runs once, in the middle of sending the next email. */
    public void beforeNext(Runnable work) {
        before = work;
    }

    /** Only this address does not work. */
    public void setBroken(String address) {
        this.brokenAddress = address;
    }

    public void setBroken(boolean broken) {
        this.broken = broken;
    }
}
