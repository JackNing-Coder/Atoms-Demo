package com.atoms.project.service;

import com.atoms.common.api.BizException;
import com.atoms.common.model.AppVersion;
import com.atoms.common.model.Project;
import com.atoms.common.repo.VersionRepo;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeCodec;
import com.atoms.common.tree.Framework;
import com.atoms.common.tree.TreeMerge;
import com.atoms.common.util.FsUtil;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 导出指定版本（默认最新成功版本）源码为 ZIP：包含完整工程源码，不含 node_modules / dist。
 */
@Service
public class ExportService {

    private final ProjectService projectService;
    private final VersionRepo versionRepo;

    public ExportService(ProjectService projectService, VersionRepo versionRepo) {
        this.projectService = projectService;
        this.versionRepo = versionRepo;
    }

    public record ExportResult(String fileName, byte[] content) {
    }

    public ExportResult export(String projectId, String versionId, String anonId) {
        Project project = projectService.requireOwned(projectId, anonId);
        AppVersion version;
        if (versionId != null && !versionId.isBlank()) {
            version = versionRepo.findByIdAndProject(versionId.trim(), projectId)
                    .orElseThrow(() -> BizException.notFound("VERSION_NOT_FOUND", "版本不存在"));
        } else {
            version = versionRepo.listByProjectDesc(projectId).stream().findFirst()
                    .orElseThrow(() -> BizException.badRequest("NO_VERSION", "项目尚无成功构建的版本，请先完成一次成功构建"));
        }
        List<FileEntry> files = TreeMerge.mergeForBuild(
                Framework.fromStored(project.framework()), FileTreeCodec.fromJson(version.fileSnapshot()));
        byte[] zip = buildZip(files);
        String baseName = FsUtil.sanitizeFileName(project.name(), "project");
        String fileName = baseName + "-v" + version.seq() + ".zip";
        return new ExportResult(fileName, zip);
    }

    private byte[] buildZip(List<FileEntry> files) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (FileEntry file : files) {
                String path = file.path();
                if (path == null || path.isBlank()) {
                    continue;
                }
                if (path.startsWith("/") || path.contains("..") || path.contains("node_modules")
                        || path.startsWith("dist/") || path.contains("/dist/")) {
                    continue;
                }
                ZipEntry entry = new ZipEntry(path);
                entry.setTime(System.currentTimeMillis());
                zos.putNextEntry(entry);
                String content = file.content() == null ? "" : file.content();
                zos.write(content.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            zos.finish();
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(500, "EXPORT_FAILED", "导出 ZIP 失败: " + e.getMessage());
        }
    }
}
