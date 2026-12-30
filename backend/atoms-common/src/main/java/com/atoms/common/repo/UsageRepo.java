package com.atoms.common.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;

@Repository
public class UsageRepo {

    private final JdbcTemplate jdbc;

    public UsageRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsertDaily(String anonId, LocalDate statDate, int delta) {
        jdbc.update("insert into usage_daily(anon_id, stat_date, gen_count) values(?,?,?) "
                        + "on duplicate key update gen_count = gen_count + values(gen_count)",
                anonId, Date.valueOf(statDate), delta);
    }
}
