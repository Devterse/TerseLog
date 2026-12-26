#!/usr/bin/env bash
# backup.sh가 만든 백업으로 DB와 업로드 이미지를 되돌린다(docs/deploy.md "백업으로 되돌리기").
#   ./restore.sh ~/terselog-backups/<백업 폴더>
# 지금 있는 DB와 이미지를 지우고 백업 내용으로 바꾼다. 백업 뒤에 쓴 글·가입은 사라진다.
set -euo pipefail
src="$(cd "${1:?사용법: ./restore.sh <백업 폴더>}" && pwd)"
cd "$(dirname "${BASH_SOURCE[0]}")"
dc() { docker compose --env-file .env.prod -f compose.prod.yml "$@"; }

# 지우기 전에 백업이 멀쩡한지 먼저 본다
gzip -dc "$src/db.sql.gz" | tail -n 1 | grep -q 'Dump completed' || { echo "멈춤: DB 백업 파일이 온전하지 않습니다" >&2; exit 1; }
tar -tzf "$src/uploads.tar.gz" > /dev/null || { echo "멈춤: 이미지 백업 파일이 온전하지 않습니다" >&2; exit 1; }

echo "지금 있는 글·회원·이미지를 모두 지우고 $src 백업으로 바꿉니다."
read -r -p "계속하려면 restore 라고 입력하세요: " answer
[ "$answer" = restore ] || { echo "취소했습니다. 바뀐 것은 없습니다."; exit 1; }

trap 'echo "복원이 중간에 멈췄습니다. app은 꺼진 상태입니다. 원인을 고친 뒤 같은 명령을 다시 실행하세요." >&2' ERR
dc up -d --wait mariadb redis
dc stop app
dc exec -T mariadb sh -c 'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb -uroot -e "DROP DATABASE IF EXISTS \`$MARIADB_DATABASE\`; CREATE DATABASE \`$MARIADB_DATABASE\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"'
gzip -dc "$src/db.sql.gz" | dc exec -T mariadb sh -c 'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb -uroot --default-character-set=utf8mb4 "$MARIADB_DATABASE"'
dc run --rm --no-deps -T --entrypoint find app /app/uploads/images -mindepth 1 -delete
gzip -dc "$src/uploads.tar.gz" | dc run --rm --no-deps -T --entrypoint tar app -C /app/uploads/images -xf -
# 로그인 정보도 비운다. 백업 뒤에 가입한 회원의 번호를 새 회원이 다시 받으면, 남은 로그인 정보로 남의 계정에 들어갈 수 있다
dc exec -T redis redis-cli FLUSHALL
dc up -d --wait app
trap - ERR
echo "복원 완료. 모든 회원이 다시 로그인해야 합니다. 화면에서 글과 이미지가 보이는지 확인하세요."
