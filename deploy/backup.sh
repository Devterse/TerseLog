#!/usr/bin/env bash
# DB와 업로드 이미지를 백업한다(docs/deploy.md "백업"). 서비스는 멈추지 않는다.
#   ./backup.sh            백업은 ~/terselog-backups/<UTC 시각>/ 에 생긴다
# 환경변수: BACKUP_DIR(저장 폴더), KEEP_DAYS(보관 일수, 기본 7. 새 백업이 성공했을 때만 오래된 것을 지운다)
# 비밀값(.env.prod)은 백업에 넣지 않는다. 비밀번호 관리 앱에 따로 보관한다.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
umask 077   # 회원 이메일과 비밀번호 해시가 들어 있으므로 이 사용자만 읽는다

BACKUP_DIR="${BACKUP_DIR:-$HOME/terselog-backups}"
KEEP_DAYS="${KEEP_DAYS:-7}"
dc() { docker compose --env-file .env.prod -f compose.prod.yml "$@"; }

mkdir -p "$BACKUP_DIR"
name="$(date -u +%Y%m%d-%H%M%S)"
tmp="$BACKUP_DIR/.incomplete-$name"   # 끝까지 성공해야 정식 이름이 된다(중간에 끊긴 백업을 정상으로 착각하지 않게)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp"

# DB를 먼저 받는다. 이미지를 먼저 받으면 그 사이에 올라온 이미지가 글에는 있고 백업에는 없을 수 있다
dc exec -T mariadb sh -c 'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb-dump -uroot --single-transaction --quick --default-character-set=utf8mb4 "$MARIADB_DATABASE"' \
  | gzip > "$tmp/db.sql.gz"
# 덤프가 끝까지 됐을 때만 마지막에 이 줄이 있다
gzip -dc "$tmp/db.sql.gz" | tail -n 1 | grep -q 'Dump completed' || { echo "백업 실패: DB 덤프가 중간에 끊겼습니다" >&2; exit 1; }

# app이 꺼져 있어도 되도록 임시 컨테이너로 볼륨을 읽는다
dc run --rm --no-deps -T --entrypoint tar app -C /app/uploads/images -cf - . | gzip > "$tmp/uploads.tar.gz"
tar -tzf "$tmp/uploads.tar.gz" > /dev/null

mv "$tmp" "$BACKUP_DIR/$name"
find "$BACKUP_DIR" -mindepth 1 -maxdepth 1 -type d -name '20??????-??????' -mtime "+$((KEEP_DAYS - 1))" -exec rm -rf {} +
echo "백업 완료: $BACKUP_DIR/$name ($(du -sh "$BACKUP_DIR/$name" | cut -f1))"
