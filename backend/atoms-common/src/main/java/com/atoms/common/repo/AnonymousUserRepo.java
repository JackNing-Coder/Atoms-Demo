package com.atoms.common.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public class AnonymousUserRepo {

    private final JdbcTemplate jdbc;

    public AnonymousUserRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String token) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("insert into anonymous_user(token, created_at, last_seen_at) values(?,?,?)",
                token, DbTime.toTs(now), DbTime.toTs(now));
    }

    public boolean exists(String token) {
        Integer count = jdbc.queryForObject("select count(*) from anonymous_user where token=?",
                Integer.class, token);
        return count != null && count > 0;
    }

    public void touch(String token) {
        jdbc.update("update anonymous_user set last_seen_at=? where token=?",
                DbTime.toTs(LocalDateTime.now()), token);
    }
}
