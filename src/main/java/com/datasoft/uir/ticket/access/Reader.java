package com.datasoft.uir.ticket.access;

import com.datasoft.uir.auth.CurrentUser;
import com.datasoft.uir.ticket.domain.Ticket;
import com.datasoft.uir.ticket.domain.TicketAssignment;
import com.datasoft.uir.user.AppUser;
import com.datasoft.uir.user.Role;
import com.datasoft.uir.user.Side;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * The person who reads or changes a ticket.
 *
 * @param actingIds the own id, and the ids of people on leave today who have this person as backup (4.3)
 */
public record Reader(CurrentUser me, Set<Long> actingIds) {

    public Role role() {
        return me.role();
    }

    public boolean isOverallAdmin() {
        return me.role() == Role.OVERALL_ADMIN;
    }

    public boolean ofClient() {
        return me.role().side() == Side.CLIENT;
    }

    /** Is it this person, or someone they stand in for? */
    public boolean is(AppUser user) {
        return user != null && actingIds.contains(user.getId());
    }

    /** Only the PM of the ticket and the Overall Administrator (4.2, rule 3). A PM who is only asked for an opinion does not. */
    public boolean seesDevelopersOf(Ticket ticket) {
        return isOverallAdmin() || (role() == Role.PROJECT_MANAGER && is(ticket.getPm()));
    }

    /** The work that this person may do: the own one first, then that of people they stand in for. */
    public List<TicketAssignment> worksOf(List<TicketAssignment> all) {
        return all.stream().filter(work -> is(work.getDeveloper()))
                .sorted(Comparator.comparing(work -> !work.getDeveloper().getId().equals(me.id()))).toList();
    }

    public boolean may(String permission) {
        return me.permissions().contains(permission);
    }
}
