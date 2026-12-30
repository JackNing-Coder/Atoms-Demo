# 构建沙箱镜像：node:20-alpine + 白名单依赖预烘焙（离线构建，无需运行时拉 npm 包）
# 构建：docker build -t atoms-builder-image:latest sandbox/
# 运行参数由 builder-service 通过 docker-socket-proxy 传入：
#   --rm --network none --cpus 1 --memory 512m --memory-swap 512m --pids-limit 256
#   --user 1000:1000 --read-only --tmpfs /tmp，仅挂载任务工作目录到 /workspace
FROM node:20-alpine

ENV NODE_ENV=production
WORKDIR /opt/atoms

# 依赖以模板 package.json 为准，构建镜像时一次性安装到 /opt/atoms/node_modules（只读缓存）
COPY template-vue-vite/package.json ./package.json
RUN npm config set registry https://registry.npmmirror.com \
    && npm install --include=dev --no-audit --no-fund --ignore-scripts \
    && npm cache clean --force \
    && mkdir -p /workspace \
    && chown -R 1000:1000 /workspace /opt/atoms

# 构建容器以非 root 用户运行，工作目录为挂载的任务目录
USER 1000:1000
WORKDIR /workspace

# 默认命令（builder 侧也会显式传入等价命令）：
# 将只读 node_modules 链接到工作目录后执行 vite build
CMD ["sh", "-c", "ln -s /opt/atoms/node_modules /workspace/node_modules 2>/dev/null || true; npm run build"]
