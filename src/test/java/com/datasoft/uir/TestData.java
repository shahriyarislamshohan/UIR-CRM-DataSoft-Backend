package com.datasoft.uir;

import com.datasoft.uir.client.Client;
import com.datasoft.uir.client.ClientProduct;
import com.datasoft.uir.ticket.domain.Priority;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketStatus;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

/** Makes new rows for a test. Every call uses new names, so tests never share data. */
public final class TestData {

    private static final AtomicInteger NUMBER = new AtomicInteger();

    private final EntityManager em;

    public TestData(EntityManager em) {
        this.em = em;
    }

    public Client client() {
        int n = NUMBER.incrementAndGet();
        Client client = new Client();
        client.setCode("C" + n);
        client.setName("Client " + n);
        em.persist(client);
        return client;
    }

    public AppUser user(Role role, Client client) {
        int n = NUMBER.incrementAndGet();
        AppUser user = new AppUser();
        user.setRole(role);
        user.setClient(client);
        user.setEmail("person" + n + "@example.com");
        user.setFullName("Person " + n);
        em.persist(user);
        return user;
    }

    public Ticket ticket() {
        Client client = client();
        ClientProduct product = new ClientProduct();
        product.setClient(client);
        product.setName("Product");
        em.persist(product);
        Ticket ticket = new Ticket();
        ticket.setTicketNo("TEST-" + NUMBER.incrementAndGet());
        ticket.setClient(client);
        ticket.setClientProduct(product);
        ticket.setTitle("Printer does not work");
        ticket.setDescription("It says paper jam");
        ticket.setReportedUrgency(Priority.NORMAL);
        ticket.setStatus(TicketStatus.NEW);
        ticket.setReporter(user(Role.ROOT_USER, client));
        ticket.setSupervisor(user(Role.CLIENT_SUPERVISOR, client));
        ticket.setSubmittedAt(Instant.parse("2026-12-30T03:00:00Z"));
        ticket.setWaitingSince(Instant.parse("2026-12-30T03:00:00Z"));
        em.persist(ticket);
        em.flush();
        return ticket;
    }
}
