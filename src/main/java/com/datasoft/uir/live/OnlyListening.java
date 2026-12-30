package com.datasoft.uir.live;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;

/** Blocks every subscription except the own queue, and everything that the browser wants to send. An error closes the connection. */
class OnlyListening implements ChannelInterceptor {

    static final String OWN_QUEUE = "/user" + LiveConfig.EVENTS;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor frame = StompHeaderAccessor.wrap(message);
        StompCommand command = frame.getCommand();
        if (command == null) {
            return message; // A heartbeat
        }
        boolean allowed = switch (command) {
            case CONNECT, STOMP -> frame.getUser() != null;
            case SUBSCRIBE -> frame.getUser() != null && OWN_QUEUE.equals(frame.getDestination());
            case UNSUBSCRIBE, DISCONNECT -> true;
            default -> false;
        };
        if (!allowed) {
            throw new MessagingException("This is not allowed on the live connection.");
        }
        return message;
    }
}
