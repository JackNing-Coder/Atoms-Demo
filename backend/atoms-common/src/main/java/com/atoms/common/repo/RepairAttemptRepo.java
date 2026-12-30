package com.atoms.common.repo;

import com.atoms.common.model.RepairAttempt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class RepairAttemptRepo {

    private static final RowMapper<RepairAttempt> MAPPER = (rs, i) -> new RepairAttempt(
            rs.getString("id"),
            rs.getString("build_job_id"),
            rs.getInt("attempt_no"),
            rs.getString("status"),
            rs.getString("patch_summary"),
            DbTime.toLdt(rs.getTimestamp("created_at")));

    private final JdbcTemplate jdbc;

    public RepairAttemptRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(RepairAttempt a) {
        jdbc.update("insert into repair_attempt(id, build_job_id, attempt_no, status, patch_summary, created_at) "
                        + "values(?,?,?,?,?,?)",
                a.id(), a.buildJobId(), a.attemptNo(), a.status(), a.patchSummary(), DbTime.toTs(a.createdAt()));
    }

    public List<RepairAttempt> listByBuildJobId(String buildJobId) {
        return jdbc.query("select * from repair_attempt where build_job_id=? order by attempt_no asc",
                MAPPER, buildJobId);
    }

    public int countByBuildJobId(String buildJobId) {
        Integer count = jdbc.queryForObject("select count(*) from repair_attempt where build_job_id=?",
                Integer.class, buildJobId);
        return count == null ? 0 : count;
    }

    public void updateStatus(String id, String status, String patchSummary) {
        jdbc.update("update repair_attempt set status=?, patch_summary=? where id=?", status, patchSummary, id);
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from repair_attempt where build_job_id in (select id from build_job where project_id=?)",
                projectId);
    }
}
