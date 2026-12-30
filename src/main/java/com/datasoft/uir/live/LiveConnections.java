package com.datasoft.uir.live;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

/**
 * An open live connection does not keep a login alive (9.3), and it must not live longer than the login: after a logout, a new password
 * or a turned-off account, it is closed.
 */
@Component
public class LiveConnections {

    private static final Logger log = LoggerFactory.getLogger(LiveConnections.class);

    private final SessionRepository<? extends Session> logins;
    private final Map<String, WebSocketSession> open = new ConcurrentHashMap<>();

    public LiveConnections(SessionRepository<? extends Session> logins) {
        this.logins = logins;
    }

    WebSocketHandler watch(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession connection) throws Exception {
                open.put(connection.getId(), connection);
                super.afterConnectionEstablished(connection);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession connection, CloseStatus status) throws Exception {
                open.remove(connection.getId());
                super.afterConnectionClosed(connection, status);
            }
        };
    }

    /** Only looks at the login, so it does not count as a use of it. */
    @Scheduled(fixedDelayString = "PT20S")
    public void closeOld() {
        open.values().forEach(connection -> {
            Object id = connection.getAttributes().get(HttpSessionHandshakeInterceptor.HTTP_SESSION_ID_ATTR_NAME);
            Session login = id == null ? null : logins.findById((String) id);
            if (login == null || login.isExpired()) {
                close(connection);
            }
        });
    }

    private void close(WebSocketSession connection) {
        open.remove(connection.getId());
        try {
            connection.close(CloseStatus.POLICY_VIOLATION);
        } catch (IOException e) {
            log.debug("A live connection was closed already");
        }
    }
}
