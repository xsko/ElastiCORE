package microsoft.sql;

import java.time.OffsetDateTime;

/** What SQL Server's driver answers for a DATETIMEOFFSET column, by the name and the method the driver's class has. */
public final class DateTimeOffset {

    private final OffsetDateTime time;

    public DateTimeOffset(OffsetDateTime time) {
        this.time = time;
    }

    public OffsetDateTime getOffsetDateTime() {
        return time;
    }
}
