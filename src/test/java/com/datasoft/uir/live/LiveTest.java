package com.datasoft.uir.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.ticket.TicketFlow;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import java.lang.reflect.Type;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** The live connection with real sockets (10.4). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveTest extends TicketFlow {

    private static final String OWN = "/user/queue/events";

    @LocalServerPort
    int port;
    @Autowired
    UirProperties properties;
    @Autowired
    LiveConnections connections;
    @Autowired
    Live live;

    private final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());

    @BeforeEach
    void company() {
        client.setMessageConverter(new SimpleMessageConverter());
        newCompany();
        linkDatasoft();
    }

    @AfterEach
    void stop() {
        client.stop();
    }

    /** One browser page that listens. */
    private final class Page extends StompSessionHandlerAdapter {

        private final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        private volatile boolean closed;
        private StompSession session;

        Page(Browser browser, String origin) throws Exception {
            WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
            headers.setOrigin(origin);
            if (browser != null) {
                headers.add("Cookie", "UIR_SESSION=" + browser.session.getValue());
            }
            session = client.connectAsync("ws://localhost:" + port + "/ws", headers, this).get(10, TimeUnit.SECONDS);
        }

        Page listen(String destination) throws Exception {
            session.subscribe(destination, this);
            // The answer to a subscription does not exist in STOMP. A short time is enough on one computer.
            Thread.sleep(400);
            return this;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            if (payload != null && headers.getDestination() != null) {
                events.add(new String((byte[]) payload, java.nio.charset.StandardCharsets.UTF_8));
            }
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            closed = true;
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers, byte[] payload, Throwable exception) {
            closed = true;
        }

        String next() throws InterruptedException {
            return events.poll(5, TimeUnit.SECONDS);
        }

        boolean isClosed() throws InterruptedException {
            for (int i = 0; i < 50 && !closed && session.isConnected(); i++) {
                Thread.sleep(100);
            }
            return closed || !session.isConnected();
        }
    }

    private Page page(Browser browser) throws Exception {
        return new Page(browser, properties.baseUrl());
    }

    @Test
    void onlyPeopleOfTheTicketHearAboutIt() throws Exception {
        Browser root = logIn(reporter);
        Browser boss = logIn(supervisor);
        Page bossPage = page(boss).listen(OWN);
        Page analyzerPage = page(logIn(analyzer)).listen(OWN);
        Page strangerPage = page(logIn(person(Role.ROOT_USER, client()))).listen(OWN);

        String ticketNo = submit(root, "Printer");
        assertThat(bossPage.next()).contains("NOTIFICATION");
        act(boss, ticketNo, "start-review", "").andExpect(status().isOk());
        assertThat(bossPage.next()).contains("\"TICKET_CHANGED\"").contains(ticketNo);
        root.post("/tickets/" + ticketNo + "/chats/REPORTER_SUPERVISOR/messages", "{\"clientMessageId\":\"%s\",\"text\":\"My secret\"}".formatted(UUID.randomUUID())).andExpect(status().isOk());
        String one = bossPage.next();
        String two = bossPage.next();
        assertThat(one + two).contains("CHAT_MESSAGE", "REPORTER_SUPERVISOR", "NOTIFICATION").doesNotContain("secret");
        // Datasoft does not know the ticket, and another company never hears of it.
        assertThat(analyzerPage.events).isEmpty();
        assertThat(strangerPage.events).isEmpty();
    }

    private com.datasoft.uir.client.Client client() {
        return save(data -> data.client());
    }

    @Test
    void aChangeThatFailsTellsNobody() throws Exception {
        Browser root = logIn(reporter);
        Browser boss = logIn(supervisor);
        String ticketNo = submit(root, "Printer");
        Page page = page(boss).listen(OWN);
        act(boss, ticketNo, "solve-myself", "\"priority\":\"HIGH\"").andExpect(status().isConflict());
        // Also when the message was on its way already and the change is undone.
        assertThatThrownBy(() -> save(data -> {
            live.ticketChanged(ticketNo);
            live.chat(List.of(supervisor.getId()), ticketNo, "REPORTER_SUPERVISOR");
            throw new IllegalStateException("undone");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(page.events.poll(1, TimeUnit.SECONDS)).isNull();
        save(data -> {
            live.chat(List.of(supervisor.getId()), ticketNo, "REPORTER_SUPERVISOR");
            return null;
        });
        assertThat(page.next()).contains("CHAT_MESSAGE");
    }

    @Test
    void aDeveloperCanListenOnlyToTheOwnQueue() throws Exception {
        AppUser other = person(Role.DEVELOPER, null);
        Browser browser = logIn(developer);
        for (String destination : List.of("/queue/events", "/queue/events-user" + other.getId(), "/user/" + other.getId() + "/queue/events", "/topic/tickets", "/user/queue/other", "/user/queue/**", "/**")) {
            Page page = page(browser);
            page.session.subscribe(destination, page);
            assertThat(page.isClosed()).as(destination).isTrue();
        }
    }

    @Test
    void theBrowserCannotSendAnything() throws Exception {
        Page victim = page(logIn(supervisor)).listen(OWN);
        for (String destination : List.of("/user/" + supervisor.getId() + "/queue/events", "/queue/events", "/app/x")) {
            Page page = page(logIn(developer));
            page.session.send(destination, "{\"type\":\"TICKET_CHANGED\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(page.isClosed()).as(destination).isTrue();
        }
        assertThat(victim.events).isEmpty();
    }

    @Test
    void withoutALoginOrFromAnotherWebsiteThereIsNoConnection() throws Exception {
        assertThatThrownBy(() -> page(null)).isInstanceOf(Exception.class);
        Browser browser = logIn(developer);
        assertThatThrownBy(() -> new Page(browser, "https://evil.example")).isInstanceOf(Exception.class);
    }

    @Test
    void afterTheLogoutTheConnectionIsClosed() throws Exception {
        Browser browser = logIn(developer);
        Page page = page(browser).listen(OWN);
        connections.closeOld();
        assertThat(page.session.isConnected()).isTrue();
        browser.post("/auth/logout", null).andExpect(status().is2xxSuccessful());
        connections.closeOld();
        assertThat(page.isClosed()).isTrue();
    }

    /** The connection alone must not keep the login alive (9.3). */
    @Test
    void anOpenConnectionIsNoUseOfTheLogin() throws Exception {
        Browser browser = logIn(developer);
        String login = new String(java.util.Base64.getDecoder().decode(browser.session.getValue()));
        String last = "SELECT LAST_ACCESS_TIME FROM SPRING_SESSION WHERE SESSION_ID = ?";
        page(browser).listen(OWN);
        long before = jdbc.sql(last).param(login).query(Long.class).single();
        connections.closeOld();
        Thread.sleep(300);
        connections.closeOld();
        assertThat(jdbc.sql(last).param(login).query(Long.class).single()).isEqualTo(before);
    }
}
