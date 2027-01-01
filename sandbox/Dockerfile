# 构建沙箱镜像：node:20-alpine + 按框架预烘焙白名单依赖（离线构建，无需运行时拉 npm 包）
# 构建：docker build -t atoms-builder-image:latest sandbox/
# 运行参数由 builder-service 通过 docker-socket-proxy 传入：
#   --rm --network none --cpus 1 --memory 1g --memory-swap 1g --pids-limit 256
#   --user 1000:1000 --read-only --tmpfs /tmp，仅挂载任务工作目录到 /workspace
FROM node:20-alpine

ENV NODE_ENV=production
WORKDIR /opt/atoms

# 分别以两套模板 package.json 安装依赖到独立目录，物理隔离避免跨框架依赖串用：
#   /opt/atoms/vue/node_modules   （真实依赖目录；父目录必须是 node_modules，Node 才能从真实路径解析同级依赖）
#   /opt/atoms/react/node_modules
#   /opt/atoms/node_modules-vue -> /opt/atoms/vue/node_modules    （对外路径，SandboxClient 软链到 /workspace/node_modules）
#   /opt/atoms/node_modules-react -> /opt/atoms/react/node_modules
COPY template-vue-vite/package.json /opt/atoms/install/vue/package.json
COPY template-react-vite/package.json /opt/atoms/install/react/package.json
RUN npm config set registry https://registry.npmmirror.com \
    && cd /opt/atoms/install/vue \
    && npm install --include=dev --no-audit --no-fund --ignore-scripts \
    && cd /opt/atoms/install/react \
    && npm install --include=dev --no-audit --no-fund --ignore-scripts \
    && mkdir -p /opt/atoms/vue /opt/atoms/react \
    && mv /opt/atoms/install/vue/node_modules /opt/atoms/vue/node_modules \
    && mv /opt/atoms/install/react/node_modules /opt/atoms/react/node_modules \
    && ln -s /opt/atoms/vue/node_modules /opt/atoms/node_modules-vue \
    && ln -s /opt/atoms/react/node_modules /opt/atoms/node_modules-react \
    && cd /opt/atoms \
    && npm cache clean --force \
    && rm -rf /opt/atoms/install \
    && mkdir -p /workspace \
    && chown -R 1000:1000 /workspace /opt/atoms

# 构建容器以非 root 用户运行，工作目录为挂载的任务目录
USER 1000:1000
WORKDIR /workspace

# 默认命令（builder 侧也会显式传入等价命令，并按项目框架选择目录）：
# 将只读 node_modules-vue 链接到工作目录后执行 vite build
CMD ["sh", "-c", "ln -s /opt/atoms/node_modules-vue /workspace/node_modules 2>/dev/null || true; npm run build"]
