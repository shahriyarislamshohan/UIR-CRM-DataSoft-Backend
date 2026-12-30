package com.datasoft.uir.auth;

import com.datasoft.uir.config.UirProperties;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Invites the first Overall Administrator (7.9), so no script has a default password. */
@Component
@Order(1)
public class FirstAdmin implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdmin.class);

    private final AppUserRepository users;
    private final PasswordLinks links;
    private final String email;
    private final TransactionTemplate transaction;

    public FirstAdmin(AppUserRepository users, PasswordLinks links, UirProperties settings, PlatformTransactionManager transactions) {
        this.users = users;
        this.links = links;
        this.email = settings.firstAdminEmail();
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (email != null && !email.isBlank()) {
            invite(LoginService.normal(email));
        }
    }

    void invite(String address) {
        transaction.executeWithoutResult(status -> {
            if (users.existsByRoleAndStatusNot(Role.OVERALL_ADMIN, UserStatus.DEACTIVATED)) {
                return;
            }
            if (users.findByEmail(address).isPresent()) {
                log.error("There is no Overall Administrator, and the email in UIR_FIRST_ADMIN_EMAIL belongs to another account");
                return;
            }
            AppUser admin = new AppUser();
            admin.setEmail(address);
            admin.setFullName("Overall Administrator");
            admin.setRole(Role.OVERALL_ADMIN);
            users.save(admin);
            links.send(admin);
            log.info("The first Overall Administrator is invited by email");
        });
    }
}
