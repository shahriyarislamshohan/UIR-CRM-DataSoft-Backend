package com.datasoft.uir.live;

import com.datasoft.uir.config.UirProperties;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

/** The live connection /ws (10.4). It only delivers: the browser can listen to its own queue and nothing else. */
@Configuration
@EnableWebSocketMessageBroker
class LiveConfig implements WebSocketMessageBrokerConfigurer {

    static final String EVENTS = "/queue/events";
    private static final long[] HEARTBEAT = {20_000, 20_000};
    /** The browser sends only a few small commands. */
    private static final int BIGGEST = 4 * 1024;

    private final UirProperties properties;
    private final LiveConnections connections;
    private final TaskScheduler scheduler;

    LiveConfig(UirProperties properties, LiveConnections connections, @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
        this.properties = properties;
        this.connections = connections;
        this.scheduler = scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        HttpSessionHandshakeInterceptor sessionId = new HttpSessionHandshakeInterceptor(List.of());
        sessionId.setCreateSession(false);
        // Another website cannot open it with the cookie of the user.
        registry.addEndpoint("/ws").setAllowedOrigins(properties.baseUrl()).addInterceptors(sessionId);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue").setHeartbeatValue(HEARTBEAT).setTaskScheduler(scheduler);
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new OnlyListening());
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(BIGGEST).addDecoratorFactory(connections::watch);
    }
}
