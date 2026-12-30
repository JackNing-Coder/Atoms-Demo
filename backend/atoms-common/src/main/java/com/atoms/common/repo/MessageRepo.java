package com.atoms.common.repo;

import com.atoms.common.model.Message;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class MessageRepo {

    private static final RowMapper<Message> MAPPER = (rs, i) -> new Message(
            rs.getString("id"),
            rs.getString("project_id"),
            rs.getString("role"),
            rs.getString("content"),
            rs.getString("status"),
            rs.getString("model"),
            rs.getString("msg_type"),
            rs.getString("version_id"),
            rs.getString("build_job_id"),
            rs.getString("parent_id"),
            DbTime.toLdt(rs.getTimestamp("created_at")));

    private final JdbcTemplate jdbc;

    public MessageRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Message m) {
        jdbc.update("insert into message(id, project_id, role, content, status, model, msg_type, version_id, "
                        + "build_job_id, parent_id, created_at) values(?,?,?,?,?,?,?,?,?,?,?)",
                m.id(), m.projectId(), m.role(), m.content(), m.status(), m.model(), m.msgType(),
                m.versionId(), m.buildJobId(), m.parentId(), DbTime.toTs(m.createdAt()));
    }

    public Optional<Message> findById(String id) {
        return jdbc.query("select * from message where id=?", MAPPER, id).stream().findFirst();
    }

    public Optional<Message> findLatestByBuildJobId(String buildJobId) {
        return jdbc.query("select * from message where build_job_id=? order by created_at desc limit 1",
                MAPPER, buildJobId).stream().findFirst();
    }

    public List<Message> listByProject(String projectId) {
        return jdbc.query("select * from message where project_id=? order by created_at asc, id asc", MAPPER, projectId);
    }

    public void updateGenerationSuccess(String id, String status, String content, String model) {
        jdbc.update("update message set status=?, content=?, model=? where id=?", status, content, model, id);
    }

    public void updateStatusAndContent(String id, String status, String content, String model) {
        jdbc.update("update message set status=?, content=?, model=coalesce(?, model) where id=?",
                status, content, model, id);
    }

    public void updateStatus(String id, String status) {
        jdbc.update("update message set status=? where id=?", status, id);
    }

    public void linkBuildJob(String messageId, String buildJobId) {
        jdbc.update("update message set build_job_id=?, status=? where id=?",
                buildJobId, Message.STATUS_BUILDING, messageId);
    }

    public void markBuildingByBuildJob(String buildJobId) {
        jdbc.update("update message set status=? where build_job_id=?", Message.STATUS_BUILDING, buildJobId);
    }

    /**
     * 构建完成后回写消息状态；versionId 非空时同时绑定版本。
     */
    public void updateByBuildJob(String buildJobId, String status, String versionId) {
        if (versionId != null) {
            jdbc.update("update message set status=?, version_id=? where build_job_id=?",
                    status, versionId, buildJobId);
        } else {
            jdbc.update("update message set status=? where build_job_id=?", status, buildJobId);
        }
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from message where project_id=?", projectId);
    }
}
