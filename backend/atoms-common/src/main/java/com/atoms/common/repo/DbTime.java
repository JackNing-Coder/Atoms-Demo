package com.atoms.common.repo;

import java.sql.Timestamp;
import java.time.LocalDateTime;

final class DbTime {

    private DbTime() {
    }

    static Timestamp toTs(LocalDateTime time) {
        return time == null ? null : Timestamp.valueOf(time);
    }

    static LocalDateTime toLdt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
