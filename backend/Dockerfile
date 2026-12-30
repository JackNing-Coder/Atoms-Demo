# syntax=docker/dockerfile:1
# 通用业务服务镜像：通过构建参数 SERVICE 指定要打包的 Maven 模块
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY . .
ARG SERVICE
# 国内 ECS 直连 Maven Central 很慢：写入阿里云镜像 settings，并用共享缓存复用 /root/.m2
RUN printf '%s\n' \
    '<settings>' \
    '  <mirrors>' \
    '    <mirror>' \
    '      <id>aliyun</id>' \
    '      <mirrorOf>*</mirrorOf>' \
    '      <name>Aliyun Maven</name>' \
    '      <url>https://maven.aliyun.com/repository/public</url>' \
    '    </mirror>' \
    '  </mirrors>' \
    '</settings>' > /opt/maven-settings.xml
RUN --mount=type=cache,target=/root/.m2 mvn -q -s /opt/maven-settings.xml -DskipTests package -pl ${SERVICE} -am

FROM eclipse-temurin:17-jre-alpine
ARG SERVICE
ENV SERVICE=${SERVICE}
WORKDIR /app
COPY --from=build /src/${SERVICE}/target/${SERVICE}-1.0.0.jar /app/app.jar
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -Duser.timezone=Asia/Shanghai -jar /app/app.jar"]
