package com.atoms.common.repo;

import com.atoms.common.model.Publish;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public class PublishRepo {

    private static final RowMapper<Publish> MAPPER = (rs, i) -> new Publish(
            rs.getString("id"),
            rs.getString("project_id"),
            rs.getString("slug"),
            rs.getString("version_id"),
            rs.getBoolean("active"),
            DbTime.toLdt(rs.getTimestamp("published_at")),
            DbTime.toLdt(rs.getTimestamp("updated_at")));

    private final JdbcTemplate jdbc;

    public PublishRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Publish p) {
        jdbc.update("insert into publish(id, project_id, slug, version_id, active, published_at, updated_at) "
                        + "values(?,?,?,?,?,?,?)",
                p.id(), p.projectId(), p.slug(), p.versionId(), p.active() ? 1 : 0,
                DbTime.toTs(p.publishedAt()), DbTime.toTs(p.updatedAt()));
    }

    public Optional<Publish> findByProject(String projectId) {
        return jdbc.query("select * from publish where project_id=?", MAPPER, projectId).stream().findFirst();
    }

    public Optional<Publish> findBySlug(String slug) {
        return jdbc.query("select * from publish where slug=?", MAPPER, slug).stream().findFirst();
    }

    public void updatePublish(String id, String versionId, boolean active, LocalDateTime updatedAt) {
        jdbc.update("update publish set version_id=?, active=?, updated_at=? where id=?",
                versionId, active ? 1 : 0, DbTime.toTs(updatedAt), id);
    }

    public void deactivate(String id, LocalDateTime updatedAt) {
        jdbc.update("update publish set active=0, updated_at=? where id=?", DbTime.toTs(updatedAt), id);
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from publish where project_id=?", projectId);
    }
}
