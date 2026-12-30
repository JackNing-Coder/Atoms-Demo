package com.atoms.common.prompt;

import com.atoms.common.llm.LlmMessage;
import com.atoms.common.tree.FileEntry;
import com.atoms.common.tree.FileTreeValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * 生成/补丁/修复提示词模板。模型必须输出 JSON 对象（protocol 描述中显式出现 JSON 关键字）。
 */
public final class PromptTemplates {

    public static final int MAX_CONTEXT_CHARS = 60_000;
    public static final int MAX_FILE_CHARS = 20_000;
    public static final int MAX_HISTORY_MESSAGES = 8;

    private static final String COMMON_RULES = """
            你是一名资深前端工程师，为「固定 Vue3 + Vite 模板」生成可在浏览器直接运行的静态前端应用。

            【工程约束】
            1. 模板入口为 index.html、src/main.js、src/App.vue、src/style.css；package.json 与 vite.config.js 由平台固定维护，你无需输出（输出也会被忽略）。
            2. 只能使用以下白名单依赖：vue、vue-router、pinia、axios、element-plus、echarts、dayjs，禁止引入其它第三方库，禁止访问外部网络接口。
            3. 生成应用是纯前端静态站点；数据持久化请使用 localStorage，示例数据可内置（mock）。
            4. 文件路径必须是相对工程根目录的 POSIX 路径（使用 / 分隔），禁止绝对路径、禁止 ..、禁止 node_modules 或 dist 目录，扩展名只能是 .vue/.js/.css/.html/.json/.svg。
            5. 文件总数不超过 60 个，单文件不超过 128KB。
            6. 代码必须完整可运行，不要出现占位 TODO；根组件必须能独立渲染出完整交互界面，界面要求美观、中文文案。
            7. 不要输出任何解释性文字，只输出一个 JSON 对象。
            """;

    private static final String FILES_PROTOCOL = """
            【本轮输出协议（首次生成完整工程）】
            只输出如下结构的 JSON 对象（不要 markdown 代码块）：
            {"files":[{"path":"index.html","content":"..."},{"path":"src/main.js","content":"..."},{"path":"src/App.vue","content":"..."}],"deps":["vue"],"summary":"一句话说明"}
            说明：
            - files：完整工程文件列表（至少包含 src/App.vue；建议覆盖 index.html、src/main.js、src/style.css 以及所有组件文件）。
            - deps：实际使用到的白名单依赖名数组。
            - summary：面向用户的简短中文摘要（不超过 200 字）。
            """;

    private static final String PATCH_PROTOCOL = """
            【本轮输出协议（在现有工程上做增量修改）】
            只输出如下结构的 JSON 对象（不要 markdown 代码块）：
            {"ops":[{"op":"update","path":"src/App.vue","content":"完整的新文件内容"},{"op":"create","path":"src/components/Foo.vue","content":"..."},{"op":"delete","path":"src/components/Old.vue"}],"summary":"一句话说明"}
            说明：
            - op 只能是 create / update / delete。
            - update 必须基于下方给出的当前文件内容做修改并返回完整新内容；create 目标不能已存在；delete 只需给出 path。
            - 未提及的文件保持不变，不要重写无关文件。
            - summary：面向用户的简短中文摘要（不超过 200 字）。
            """;

    private PromptTemplates() {
    }

    public static List<LlmMessage> generateFiles(List<FileEntry> currentTree, List<LlmMessage> history, String userRequest) {
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(COMMON_RULES + "\n" + FILES_PROTOCOL));
        appendHistory(messages, history);
        StringBuilder user = new StringBuilder();
        user.append("【当前模板基础文件（可覆盖，但 package.json 与 vite.config.js 固定）】\n");
        user.append(renderTree(currentTree, 12_000));
        user.append("\n【用户需求】\n").append(userRequest);
        user.append("\n请按要求输出完整工程的 JSON。");
        messages.add(LlmMessage.user(user.toString()));
        return messages;
    }

    public static List<LlmMessage> generatePatch(List<FileEntry> currentTree, List<LlmMessage> history, String userRequest) {
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(COMMON_RULES + "\n" + PATCH_PROTOCOL));
        appendHistory(messages, history);
        StringBuilder user = new StringBuilder();
        user.append("【当前工程文件】\n");
        user.append(renderTree(currentTree, MAX_CONTEXT_CHARS));
        user.append("\n【用户追问】\n").append(userRequest);
        user.append("\n请仅输出增量补丁的 JSON。");
        messages.add(LlmMessage.user(user.toString()));
        return messages;
    }

    public static List<LlmMessage> repair(List<FileEntry> tree, String logTail) {
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system(COMMON_RULES + "\n" + PATCH_PROTOCOL
                + "\n【修复场景】构建失败，请根据错误日志定位问题，输出能修复构建错误的最小增量补丁 JSON。"));
        StringBuilder user = new StringBuilder();
        user.append("【构建错误日志（尾部）】\n").append(logTail == null ? "" : logTail);
        user.append("\n【当前工程文件】\n").append(renderTree(tree, MAX_CONTEXT_CHARS));
        user.append("\n请输出修复补丁的 JSON。");
        messages.add(LlmMessage.user(user.toString()));
        return messages;
    }

    public static String renderTree(List<FileEntry> tree, int budgetChars) {
        if (tree == null || tree.isEmpty()) {
            return "（暂无文件）\n";
        }
        StringBuilder sb = new StringBuilder();
        for (FileEntry file : tree) {
            if (sb.length() >= budgetChars) {
                sb.append("\n...（其余文件因上下文长度限制省略）\n");
                break;
            }
            sb.append("--- FILE: ").append(file.path()).append(" ---\n");
            String content = file.content() == null ? "" : file.content();
            if (content.length() > MAX_FILE_CHARS) {
                content = content.substring(0, MAX_FILE_CHARS) + "\n...（文件过长已截断）";
            }
            int remaining = budgetChars - sb.length();
            if (content.length() > remaining) {
                content = content.substring(0, Math.max(0, remaining - 20)) + "\n...（已截断）";
            }
            sb.append(content).append("\n");
        }
        return sb.toString();
    }

    private static void appendHistory(List<LlmMessage> messages, List<LlmMessage> history) {
        if (history == null || history.isEmpty()) {
            return;
        }
        int from = Math.max(0, history.size() - MAX_HISTORY_MESSAGES);
        for (LlmMessage m : history.subList(from, history.size())) {
            String role = m.role() == null ? "user" : m.role().toLowerCase();
            if (!"user".equals(role) && !"assistant".equals(role)) {
                continue;
            }
            String content = m.content() == null ? "" : m.content();
            if (content.length() > 2000) {
                content = content.substring(0, 2000) + "...";
            }
            messages.add(new LlmMessage(role, content));
        }
    }

    public static String depsDescription() {
        return String.join("、", FileTreeValidator.whitelistDeps());
    }
}
