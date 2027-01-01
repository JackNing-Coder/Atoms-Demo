package com.atoms.common.repo;

import com.atoms.common.model.Project;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ProjectRepo {

    private static final RowMapper<Project> MAPPER = (rs, i) -> new Project(
            rs.getString("id"),
            rs.getString("anon_id"),
            rs.getString("name"),
            rs.getString("framework"),
            rs.getString("status"),
            rs.getString("current_version_id"),
            rs.getString("preview_version_id"),
            rs.getString("active_build_job_id"),
            DbTime.toLdt(rs.getTimestamp("created_at")),
            DbTime.toLdt(rs.getTimestamp("updated_at")));

    private final JdbcTemplate jdbc;

    public ProjectRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Project p) {
        jdbc.update("insert into project(id, anon_id, name, framework, status, current_version_id, preview_version_id, "
                        + "active_build_job_id, created_at, updated_at) values(?,?,?,?,?,?,?,?,?,?)",
                p.id(), p.anonId(), p.name(), p.framework(), p.status(), p.currentVersionId(), p.previewVersionId(),
                p.activeBuildJobId(), DbTime.toTs(p.createdAt()), DbTime.toTs(p.updatedAt()));
    }

    public Optional<Project> findById(String id) {
        List<Project> list = jdbc.query("select * from project where id=?", MAPPER, id);
        return list.stream().findFirst();
    }

    public Optional<Project> findByIdAndAnon(String id, String anonId) {
        List<Project> list = jdbc.query("select * from project where id=? and anon_id=?", MAPPER, id, anonId);
        return list.stream().findFirst();
    }

    public List<Project> listByAnon(String anonId) {
        return jdbc.query("select * from project where anon_id=? order by updated_at desc, created_at desc", MAPPER, anonId);
    }

    public List<Project> listAll() {
        return jdbc.query("select * from project order by updated_at desc", MAPPER);
    }

    public void updateName(String id, String name) {
        jdbc.update("update project set name=?, updated_at=? where id=?", name, DbTime.toTs(LocalDateTime.now()), id);
    }

    public void touch(String id) {
        jdbc.update("update project set updated_at=? where id=?", DbTime.toTs(LocalDateTime.now()), id);
    }

    public void markBuildStarted(String id, String buildJobId) {
        jdbc.update("update project set active_build_job_id=?, updated_at=? where id=?",
                buildJobId, DbTime.toTs(LocalDateTime.now()), id);
    }

    public void markBuildSuccess(String id, String versionId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("update project set current_version_id=?, preview_version_id=?, active_build_job_id=null, "
                + "status=?, updated_at=? where id=?", versionId, versionId, Project.STATUS_READY, DbTime.toTs(now), id);
    }

    public void markBuildFailed(String id) {
        jdbc.update("update project set active_build_job_id=null, updated_at=? where id=?",
                DbTime.toTs(LocalDateTime.now()), id);
    }

    public void deleteById(String id) {
        jdbc.update("delete from project where id=?", id);
    }
}
