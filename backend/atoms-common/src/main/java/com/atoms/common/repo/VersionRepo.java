package com.atoms.common.repo;

import com.atoms.common.model.AppVersion;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class VersionRepo {

    private static final RowMapper<AppVersion> MAPPER = (rs, i) -> new AppVersion(
            rs.getString("id"),
            rs.getString("project_id"),
            rs.getInt("seq"),
            rs.getString("name"),
            rs.getString("summary"),
            rs.getString("model"),
            rs.getString("file_snapshot"),
            rs.getString("artifact_rel_path"),
            rs.getString("build_job_id"),
            DbTime.toLdt(rs.getTimestamp("created_at")));

    private final JdbcTemplate jdbc;

    public VersionRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(AppVersion v) {
        jdbc.update("insert into `version`(id, project_id, seq, name, summary, model, file_snapshot, "
                        + "artifact_rel_path, build_job_id, created_at) values(?,?,?,?,?,?,?,?,?,?)",
                v.id(), v.projectId(), v.seq(), v.name(), v.summary(), v.model(), v.fileSnapshot(),
                v.artifactRelPath(), v.buildJobId(), DbTime.toTs(v.createdAt()));
    }

    public Optional<AppVersion> findById(String id) {
        return jdbc.query("select * from `version` where id=?", MAPPER, id).stream().findFirst();
    }

    public Optional<AppVersion> findByIdAndProject(String id, String projectId) {
        return jdbc.query("select * from `version` where id=? and project_id=?", MAPPER, id, projectId)
                .stream().findFirst();
    }

    public Optional<AppVersion> findByBuildJobId(String buildJobId) {
        return jdbc.query("select * from `version` where build_job_id=? order by seq desc limit 1",
                MAPPER, buildJobId).stream().findFirst();
    }

    public List<AppVersion> listByProjectDesc(String projectId) {
        return jdbc.query("select * from `version` where project_id=? order by seq desc", MAPPER, projectId);
    }

    public int maxSeq(String projectId) {
        Integer max = jdbc.queryForObject("select coalesce(max(seq), 0) from `version` where project_id=?",
                Integer.class, projectId);
        return max == null ? 0 : max;
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from `version` where project_id=?", projectId);
    }
}
