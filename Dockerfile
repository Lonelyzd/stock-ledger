# ---------- build stage ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 先只拷 pom，最大化利用依赖缓存
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests

# ---------- runtime stage ----------
FROM eclipse-temurin:17-jre

ENV TZ=Asia/Shanghai \
    DB_PATH=/data/portfolio.db \
    JAVA_OPTS="-Xms128m -Xmx256m"

WORKDIR /app
COPY --from=build /build/target/stock-ledger.jar /app/app.jar
COPY docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh

RUN mkdir -p /data \
    && (id -u app >/dev/null 2>&1 || useradd -m -u 10001 app) \
    && chown -R app:app /app /data \
    && sed -i 's/\r$//' /usr/local/bin/docker-entrypoint.sh \
    && chmod +x /usr/local/bin/docker-entrypoint.sh

VOLUME ["/data"]
EXPOSE 8080

# 入口以 root 启动：先尝试修正挂载数据目录属主并降权到 app 运行；
# 若挂载卷不支持 chown（如 Windows/macOS 桌面版 bind mount），回退 root 运行，
# 避免 SQLite 打开 /data/portfolio.db 报 Permission denied。
ENTRYPOINT ["/usr/local/bin/docker-entrypoint.sh"]
