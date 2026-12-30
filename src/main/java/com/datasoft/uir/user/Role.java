package com.datasoft.uir.user;

public enum Role {
    ROOT_USER("Root User", Side.CLIENT),
    CLIENT_SUPERVISOR("Client Supervisor", Side.CLIENT),
    INTERNAL_SOLVER("Internal Solver", Side.CLIENT),
    CLIENT_ADMIN("Client Administrator", Side.CLIENT),
    ISSUE_ANALYZER("Issue Analyzer", Side.DATASOFT),
    PROJECT_MANAGER("Project Manager", Side.DATASOFT),
    DEVELOPER("Developer", Side.DATASOFT),
    DATASOFT_ADMIN("Datasoft Administrator", Side.DATASOFT),
    OVERALL_ADMIN("Overall Administrator", Side.SYSTEM);

    private final String label;
    private final Side side;

    Role(String label, Side side) {
        this.label = label;
        this.side = side;
    }

    public String label() {
        return label;
    }

    public Side side() {
        return side;
    }
}
