package com.atoms.common.repo;

import com.atoms.common.model.BuildJob;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class BuildJobRepo {

    private static final RowMapper<BuildJob> MAPPER = (rs, i) -> new BuildJob(
            rs.getString("id"),
            rs.getString("project_id"),
            rs.getString("version_key"),
            rs.getString("candidate_tree"),
            rs.getString("status"),
            rs.getInt("attempt"),
            rs.getString("error_summary"),
            rs.getString("log_text"),
            rs.getString("artifact_rel_path"),
            rs.getString("source"),
            DbTime.toLdt(rs.getTimestamp("created_at")),
            DbTime.toLdt(rs.getTimestamp("started_at")),
            DbTime.toLdt(rs.getTimestamp("finished_at")));

    private final JdbcTemplate jdbc;

    public BuildJobRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(BuildJob j) {
        jdbc.update("insert into build_job(id, project_id, version_key, candidate_tree, status, attempt, "
                        + "error_summary, log_text, artifact_rel_path, source, created_at, started_at, finished_at) "
                        + "values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                j.id(), j.projectId(), j.versionKey(), j.candidateTree(), j.status(), j.attempt(),
                j.errorSummary(), j.logText(), j.artifactRelPath(), j.source(),
                DbTime.toTs(j.createdAt()), DbTime.toTs(j.startedAt()), DbTime.toTs(j.finishedAt()));
    }

    public Optional<BuildJob> findById(String id) {
        return jdbc.query("select * from build_job where id=?", MAPPER, id).stream().findFirst();
    }

    public Optional<BuildJob> findByVersionKey(String versionKey) {
        return jdbc.query("select * from build_job where version_key=?", MAPPER, versionKey).stream().findFirst();
    }

    public Optional<BuildJob> findLatestByProject(String projectId) {
        return jdbc.query("select * from build_job where project_id=? order by created_at desc limit 1",
                MAPPER, projectId).stream().findFirst();
    }

    /**
     * QUEUED -> BUILDING 的条件更新；返回 0 表示任务已被其它消费者接走或状态不允许。
     */
    public int markBuilding(String id, LocalDateTime startedAt) {
        return jdbc.update("update build_job set status=?, started_at=?, error_summary=null where id=? and status=?",
                BuildJob.BUILDING, DbTime.toTs(startedAt), id, BuildJob.QUEUED);
    }

    public void markSuccess(String id, String artifactRelPath, String logText, LocalDateTime finishedAt) {
        jdbc.update("update build_job set status=?, artifact_rel_path=?, log_text=?, error_summary=null, finished_at=? where id=?",
                BuildJob.BUILT, artifactRelPath, logText, DbTime.toTs(finishedAt), id);
    }

    public void markFailed(String id, String errorSummary, String logText, LocalDateTime finishedAt) {
        jdbc.update("update build_job set status=?, error_summary=?, log_text=?, finished_at=? where id=?",
                BuildJob.FAILED, errorSummary, logText, DbTime.toTs(finishedAt), id);
    }

    public void resetForRetry(String id) {
        jdbc.update("update build_job set status=?, attempt=attempt+1, error_summary=null, log_text=null, "
                        + "artifact_rel_path=null, started_at=null, finished_at=null where id=?",
                BuildJob.QUEUED, id);
    }

    public List<BuildJob> listQueuedBefore(LocalDateTime cutoff, int limit) {
        return jdbc.query("select * from build_job where status=? and created_at < ? order by created_at asc limit " + Math.max(1, limit),
                MAPPER, BuildJob.QUEUED, DbTime.toTs(cutoff));
    }

    public List<BuildJob> listBuildingBefore(LocalDateTime cutoff, int limit) {
        return jdbc.query("select * from build_job where status=? and started_at is not null and started_at < ? order by started_at asc limit " + Math.max(1, limit),
                MAPPER, BuildJob.BUILDING, DbTime.toTs(cutoff));
    }

    public void clearBuildJobLink(String buildJobId) {
        jdbc.update("update project set active_build_job_id=null where active_build_job_id=?", buildJobId);
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from build_job where project_id=?", projectId);
    }
}
