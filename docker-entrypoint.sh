#!/bin/sh
# 容器入口：确保 SQLite 数据目录对运行用户可写，尽量以非 root 的 app 用户启动。
set -e

DATA_DIR=$(dirname "$DB_PATH")
mkdir -p "$DATA_DIR"

APP_UID=$(id -u app)
APP_GID=$(id -g app)

# 以 app 身份探测数据目录与数据库文件是否可写
can_app_write() {
  setpriv --reuid="$APP_UID" --regid="$APP_GID" --clear-groups \
    sh -c 'test -w "$1" && { [ ! -e "$2" ] || test -w "$2"; }' _ "$DATA_DIR" "$DB_PATH" 2>/dev/null
}

# 宿主机 bind mount 常把目录挂成 root 属主（镜像内 chown 被挂载覆盖），先尝试修正属主
if ! can_app_write; then
  chown -R app:app "$DATA_DIR" 2>/dev/null || true
fi

if can_app_write; then
  exec setpriv --reuid="$APP_UID" --regid="$APP_GID" --clear-groups \
    env HOME=/home/app java $JAVA_OPTS -jar /app/app.jar
fi

echo "[entrypoint] WARN: app 用户无法写入 $DATA_DIR（挂载卷不支持 chown），回退以 root 运行" >&2
exec java $JAVA_OPTS -jar /app/app.jar
