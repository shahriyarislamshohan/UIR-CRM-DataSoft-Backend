package com.datasoft.uir.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.datasoft.uir.IntegrationTest;
import com.datasoft.uir.client.ClientRepository;
import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.user.Role;
import jakarta.persistence.EntityManager;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

class DemoPeopleTest extends IntegrationTest {

    @Autowired
    EntityManager em;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    PlatformTransactionManager transactions;

    private DemoPeople demo(ClientRepository clients, String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        UirProperties settings = new UirProperties("http://localhost", "x".repeat(32), null, "uir@example.com", "target", true, "Demo-Password-1");
        return new DemoPeople(em, clients, jdbc, encoder, settings, environment, transactions);
    }

    @Test
    void uirDoesNotStartWithDemoPeopleOutsideTheProfileDev() {
        ClientRepository clients = mock(ClientRepository.class);
        for (String[] profiles : new String[][] {{}, {"prod"}, {"test"}}) {
            assertThatIllegalStateException().isThrownBy(() -> demo(clients, profiles)).withMessageContaining("only for the profile dev");
        }
    }

    @Test
    void uirDoesNotStartWithDemoPeopleAtARealAddress() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("dev");
        UirProperties real = new UirProperties("https://uir.example.com", "x".repeat(32), null, "uir@example.com", "target", true, "Demo-Password-1");
        assertThatIllegalStateException().isThrownBy(() -> new DemoPeople(em, mock(ClientRepository.class), jdbc, encoder, real, environment, transactions))
                .withMessageContaining("without the profile dev");
    }

    /** For start-lan-test.ps1. Without its setting, or at the name of a real server, UIR still refuses. */
    @Test
    void onlyTheTestInTheLocalNetworkMayHaveDemoPeopleWithHttps() {
        startAt("https://192.168.1.5:14271", "true");
        for (String[] refused : new String[][] {{"https://192.168.1.5:14271", "false"}, {"https://uir.example.com", "true"}, {"https://192.168.1.5.example.com:14271", "true"}}) {
            assertThatIllegalStateException().isThrownBy(() -> startAt(refused[0], refused[1])).withMessageContaining("without the profile dev");
        }
    }

    private void startAt(String address, String lanTest) {
        MockEnvironment environment = new MockEnvironment().withProperty("uir.lan-test", lanTest);
        environment.setActiveProfiles("dev");
        UirProperties settings = new UirProperties(address, "x".repeat(32), null, "uir@example.com", "target", true, "Demo-Password-1");
        new DemoPeople(em, mock(ClientRepository.class), jdbc, encoder, settings, environment, transactions);
    }

    @Test
    @Transactional
    void thereIsADemoPersonForEveryRole() {
        ClientRepository none = mock(ClientRepository.class);
        when(none.count()).thenReturn(0L);
        demo(none, "dev").make();
        em.flush();

        assertThat(jdbc.sql("SELECT DISTINCT role FROM app_user WHERE status = 'ACTIVE' AND email IN ('nusrat@example.com', 'farhan@example.com', "
                + "'imran@example.com', 'tahmina@example.com', 'sadia@example.com', 'arif@example.com', 'rakib@example.com', 'kamrul@example.com', "
                + "'shamima@example.com')").query(String.class).list()).containsExactlyInAnyOrderElementsOf(Stream.of(Role.values()).map(Enum::name).toList());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM client WHERE code IN ('BKASH', 'ABBANK')").query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void realDataIsNeverMixedWithDemoPeople() {
        ClientRepository some = mock(ClientRepository.class);
        when(some.count()).thenReturn(1L);
        demo(some, "dev").make();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM app_user WHERE email = 'nusrat@example.com'").query(Integer.class).single()).isZero();
    }
}
