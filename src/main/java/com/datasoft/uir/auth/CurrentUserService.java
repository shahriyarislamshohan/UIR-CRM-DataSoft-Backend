package com.datasoft.uir.auth;

import com.datasoft.uir.common.Secrets;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.AppUserRepository;
import com.datasoft.uir.user.RolePermissionRepository;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CurrentUserService {

    private final AppUserRepository users;
    private final RolePermissionRepository permissions;
    private final Secrets secrets;

    public CurrentUserService(AppUserRepository users, RolePermissionRepository permissions, Secrets secrets) {
        this.secrets = secrets;
        this.users = users;
        this.permissions = permissions;
    }

    /** Empty when the person may not use UIR any more. */
    public Optional<CurrentUser> load(long id) {
        return users.findWithClient(id).filter(AppUser::mayLogIn).map(user -> new CurrentUser(user.getId(), user.getRole(),
                user.getClient() == null ? null : user.getClient().getId(), permissions.codesOf(user.getRole()),
                secrets.markOf(user.getPasswordHash())));
    }
}
