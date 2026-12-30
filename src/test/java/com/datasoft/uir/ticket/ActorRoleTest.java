package com.datasoft.uir.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import com.datasoft.uir.ticket.domain.ActorRole;
import com.datasoft.uir.user.Role;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ActorRoleTest {

    @Test
    void hasEveryRoleAndOnlySystemMore() {
        assertThat(ActorRole.values()).hasSize(Role.values().length + 1).contains(ActorRole.SYSTEM)
                .containsAll(Arrays.stream(Role.values()).map(ActorRole::of).toList());
    }
}
