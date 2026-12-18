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

RUN mkdir -p /data \
    && (id -u app >/dev/null 2>&1 || useradd -m -u 10001 app) \
    && chown -R app:app /app /data

USER app
VOLUME ["/data"]
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
