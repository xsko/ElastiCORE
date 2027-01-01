package oracle.sql;

import java.sql.Connection;
import java.sql.Timestamp;

/** What Oracle's driver answers for a TIMESTAMP WITH LOCAL TIME ZONE column, by the name and the method its class has. */
public final class TIMESTAMPLTZ {

    private final Timestamp time;

    public TIMESTAMPLTZ(Timestamp time) {
        this.time = time;
    }

    /** Read by a connection of the driver's alone. */
    public Timestamp timestampValue(Connection connection) {
        return connection instanceof oracle.jdbc.OracleConnection ? time : null;
    }
}
