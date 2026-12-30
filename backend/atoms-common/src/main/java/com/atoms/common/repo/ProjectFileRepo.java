package com.atoms.common.repo;

import com.atoms.common.model.ProjectFile;
import com.atoms.common.tree.FileEntry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Repository
public class ProjectFileRepo {

    private static final RowMapper<ProjectFile> MAPPER = (rs, i) -> new ProjectFile(
            rs.getLong("id"),
            rs.getString("project_id"),
            rs.getString("path"),
            rs.getString("content"),
            DbTime.toLdt(rs.getTimestamp("updated_at")));

    private final JdbcTemplate jdbc;

    public ProjectFileRepo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ProjectFile> listByProject(String projectId) {
        return jdbc.query("select * from project_file where project_id=? order by path", MAPPER, projectId);
    }

    public List<FileEntry> loadTree(String projectId) {
        List<ProjectFile> files = listByProject(projectId);
        List<FileEntry> tree = new ArrayList<>();
        for (ProjectFile f : files) {
            tree.add(new FileEntry(f.path(), f.content()));
        }
        return tree;
    }

    /**
     * 全量替换工作文件树：先删除再写入，调用方事务保证原子性。
     */
    @Transactional
    public void replaceAll(String projectId, List<FileEntry> files) {
        jdbc.update("delete from project_file where project_id=?", projectId);
        if (files == null || files.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<Object[]> args = new ArrayList<>();
        for (FileEntry f : files) {
            args.add(new Object[]{projectId, f.path(), f.content() == null ? "" : f.content(), DbTime.toTs(now)});
        }
        jdbc.batchUpdate("insert into project_file(project_id, path, content, updated_at) values(?,?,?,?)", args);
    }

    public void deleteByProject(String projectId) {
        jdbc.update("delete from project_file where project_id=?", projectId);
    }
}
