package com.datasoft.uir.user;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RolePermissionRepository extends JpaRepository<RolePermission, RolePermission.Id> {

    @Query("SELECT p.id.permissionCode FROM RolePermission p WHERE p.id.role = :role ORDER BY p.id.permissionCode")
    List<String> codesOf(Role role);
}
