#!/usr/bin/env bash
# 확인용 서버를 띄우고 지운다. 운영 compose(deploy/compose.prod.yml)와 Caddyfile은 고치지 않고 check.yml만 겹쳐 쓴다.
#   stack.sh build | up | down | dc <docker compose 인자...>
# 개발용 compose와 프로젝트 이름·볼륨·포트가 모두 다르다. 비밀값은 실행마다 새로 만들어 작업 폴더(저장소 밖)에만 둔다.
set -euo pipefail
export HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../../.." && pwd)"
export WORK="${VERIFY_WORK:-${TMPDIR:-/tmp}/terselog-verify}"
PROJECT=terselog-verify
IMAGE=ghcr.io/devterse/terselog:verify
BLOG=https://blog.terselog.localhost:19443
API=https://api.terselog.localhost:18443

find_front() {
  local d
  for d in "${FRONT_DIR:-}" "$ROOT/../TerseLog-Front" "$ROOT/../terselog-front"; do
    [ -n "$d" ] && [ -f "$d/package.json" ] && { (cd "$d" && pwd); return; }
  done
  return 0
}

dc() {
  local files=(-f "$ROOT/deploy/compose.prod.yml" -f "$HERE/check.yml")
  # RELAX=1: 횟수 제한을 풀어 데이터를 많이 만든다. 없으면 운영 기본값
  if [ "${RELAX:-}" = 1 ]; then files+=(-f "$HERE/relax.yml"); fi
  if [ -f "$WORK/jar-image" ]; then files+=(-f "$HERE/jar-image.yml"); fi
  docker compose -p "$PROJECT" --env-file "$WORK/env" "${files[@]}" "$@"
}

build() {
  mkdir -p "$WORK"; rm -f "$WORK/jar-image"
  if [ "${JAR_IMAGE:-}" != 1 ] && docker build -t "$IMAGE" "$ROOT" > "$WORK/build.log" 2>&1; then
    echo "이미지: 운영 Dockerfile로 빌드함"
  else
    # 클라우드 세션처럼 이미지 빌드 안에서 외부로 못 나가는 환경용
    echo "주의: 운영 Dockerfile 대신 이 기계에서 만든 jar로 이미지를 만든다(Dockerfile은 확인되지 않음). 이유: $WORK/build.log"
    # shellcheck disable=SC2086
    (cd "$ROOT" && ./gradlew ${GRADLE_ARGS:-} bootJar --console=plain > "$WORK/jar.log" 2>&1) || { tail -20 "$WORK/jar.log"; exit 1; }
    rm -rf "$WORK/ctx"; mkdir -p "$WORK/ctx"
    cp "$(ls -t "$ROOT"/build/libs/terselog-*.jar | grep -v plain | head -1)" "$WORK/ctx/app.jar"
    printf '%s\n' 'FROM eclipse-temurin:25-jre' 'WORKDIR /app' \
      'RUN groupadd --gid 10001 terselog && useradd --uid 10001 --gid terselog --no-create-home terselog && mkdir -p uploads/images && chown -R terselog:terselog uploads' \
      'COPY app.jar .' 'USER terselog' 'ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50.0 -XX:+ExitOnOutOfMemoryError"' 'ENV MALLOC_ARENA_MAX=2' \
      'ENTRYPOINT ["java", "-jar", "app.jar"]' > "$WORK/ctx/Dockerfile"
    docker build -t "$IMAGE" "$WORK/ctx" > "$WORK/build2.log" 2>&1 || { tail -20 "$WORK/build2.log"; exit 1; }
    touch "$WORK/jar-image"
  fi
  local front; front="$(find_front)"
  rm -rf "$WORK/dist"; mkdir -p "$WORK/dist"
  if [ -z "$front" ]; then echo "주의: 프론트 저장소를 못 찾음(FRONT_DIR로 지정). 화면 확인은 건너뛴다"; return; fi
  [ -d "$front/node_modules" ] || (cd "$front" && npm ci > "$WORK/npm.log" 2>&1)
  (cd "$front" && VITE_API_BASE_URL="$API" npx vite build --outDir "$WORK/dist" --emptyOutDir > "$WORK/front.log" 2>&1) || { tail -20 "$WORK/front.log"; exit 1; }
  echo "프론트: $front ($(git -C "$front" rev-parse --short HEAD))"
}

write_env() {
  local mail; mail="$(openssl rand -hex 16)"
  (umask 077; {
    # 견본의 값이 있는 줄을 그대로 쓰고, 뒤에서 확인용 값으로 덮는다(같은 이름은 마지막 값이 쓰인다)
    grep -E '^[A-Z_]+=.+' "$ROOT/deploy/.env.prod.example"
    printf '%s\n' TERSELOG_TAG=verify API_DOMAIN=api.terselog.localhost HTTP_PORT=18080 HTTPS_PORT=18443 MANAGEMENT_HOST_PORT=18081 MARIADB_HOST_PORT=13306 REDIS_HOST_PORT=16379 \
      "MARIADB_PASSWORD=$(openssl rand -hex 32)" "MARIADB_ROOT_PASSWORD=$(openssl rand -hex 32)" "REDIS_PASSWORD=$(openssl rand -hex 32)" \
      "JWT_SECRET=$(openssl rand -base64 48)" "APP_CORS_ALLOWED_ORIGIN_PATTERNS=$BLOG" "APP_IMAGE_PUBLIC_BASE_URL=$API" \
      SPRING_MAIL_HOST=mailpit SPRING_MAIL_PORT=1025 "SPRING_MAIL_PASSWORD=$mail" \
      "APP_PASSWORD_RESET_LINK_BASE=$BLOG/password-reset" "APP_EMAIL_VERIFICATION_LINK_BASE=$BLOG/verify-email" \
      ADMIN_EMAIL=check-admin@example.com ADMIN_NICKNAME=확인관리자 ADMIN_PASSWORD=Check-admin-1
  } > "$WORK/env")
  mkdir -p "$WORK/mail"
  openssl req -x509 -newkey rsa:2048 -nodes -days 3 -subj /CN=mailpit -addext subjectAltName=DNS:mailpit \
    -keyout "$WORK/mail/key.pem" -out "$WORK/mail/cert.pem" 2> /dev/null
  chmod 644 "$WORK/mail/key.pem"   # 컨테이너 사용자가 읽는다(확인용 자체 서명 키)
}

case "${1:-}" in
  build) build ;;
  up)
    # 지난 실행이 남긴 볼륨이 있으면 비밀번호가 맞지 않는다. 이 프로젝트 것만 지우고 새로 시작한다
    if [ -f "$WORK/env" ]; then dc down -v --remove-orphans > /dev/null 2>&1 || true; fi
    write_env
    RELAX=1 dc up -d --wait 2>&1 | tail -1
    echo "준비됨: 화면 $BLOG / API $API / 메일 http://localhost:18025" ;;
  down)
    if [ -f "$WORK/env" ]; then dc down -v --remove-orphans 2>&1 | tail -1; fi
    rm -rf "$WORK/env" "$WORK/mail" "$WORK/ctx"
    echo "정리됨(화면 캡처와 빌드 기록은 $WORK에 남음)" ;;
  dc) shift; dc "$@" ;;
  *) sed -n '2,5p' "$0"; exit 2 ;;
esac
