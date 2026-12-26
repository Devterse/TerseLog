# syntax=docker/dockerfile:1
# 운영 앱 이미지(docs/environment.md "컨테이너 이미지"). 프로필·비밀값은 넣지 않는다(compose가 환경변수로 준다).
#   docker build -t terselog:dev .

# ---- 빌드: bootJar(테스트 제외) 후 Boot jarmode로 레이어별 디렉터리로 푼다 ----
# jar는 아키텍처와 무관하므로 빌드 단계는 빌드 기계 아키텍처($BUILDPLATFORM)에서 한 번만 돈다
# (멀티 아키텍처 빌드에서 Gradle을 QEMU로 아키텍처마다 돌리지 않는다. 실행 단계만 대상 아키텍처로 만든다)
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Gradle 배포본·의존성은 BuildKit 캐시 마운트(/root/.gradle)에 남겨 다음 빌드에서 다시 받지 않는다
COPY gradlew settings.gradle build.gradle lombok.config ./
COPY gradle/wrapper/ gradle/wrapper/
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew bootJar --no-daemon --console=plain \
    && cp build/libs/terselog-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# ---- 실행 ----
FROM eclipse-temurin:25-jre
WORKDIR /app

# root가 아닌 전용 사용자. UID를 고정해 호스트 볼륨(업로드 폴더) 권한을 맞추기 쉽게 한다
ARG APP_UID=10001
RUN groupadd --gid ${APP_UID} terselog \
    && useradd --uid ${APP_UID} --gid terselog --no-create-home --shell /usr/sbin/nologin terselog \
    && mkdir -p /app/uploads/images \
    && chown -R terselog:terselog /app/uploads

# compose 헬스 체크용 curl(127.0.0.1:8081/actuator/health/liveness). temurin jre 이미지에는 curl·wget이 없다
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 바뀌는 빈도가 낮은 레이어부터 복사한다(코드만 바뀌면 application 레이어만 새로 만들어진다)
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER terselog

# JVM 기본값(컨테이너 메모리 기준). exec 형식 ENTRYPOINT는 셸 변수를 펼치지 않으므로 JVM이 직접 읽는 JAVA_TOOL_OPTIONS로 주고,
# 같은 이름의 환경변수로 통째로 덮어쓴다(덮어쓸 때 ExitOnOutOfMemoryError도 다시 넣는다). 운영 compose는 지금 이 변수를
# 넘기지 않으므로, 덮어쓰려면 deploy/compose.prod.yml app의 environment에 추가해야 한다(.env.prod에만 넣으면 전달되지 않는다).
#   MaxRAMPercentage=50: 힙 밖 메모리(메타스페이스·코드 캐시 약 175MB + JVM 밖 네이티브 약 300MB)가 제한의 25%보다 커서
#     75%는 1g 제한에서 부하가 이어지면 cgroup OOM kill(137)됐다(실측, docs/environment.md "컨테이너 이미지").
#     컨테이너 메모리 제한이 없으면 호스트 메모리 기준이 되므로 compose에서 메모리 제한을 둔다
#   ExitOnOutOfMemoryError: OOM 뒤 반쯤 망가진 상태로 떠 있지 않고 종료해 재시작 정책이 새로 띄우게 한다
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50.0 -XX:+ExitOnOutOfMemoryError"
# glibc malloc arena 수 제한: 스레드마다 arena가 늘어 생기는 네이티브 메모리를 줄인다(원인·감소량은 추정, 측정은 docs/environment.md "컨테이너 이미지").
# MaxRAMPercentage와 같이 compose가 넘기지 않으므로 바꾸려면 app의 environment에 추가한다
ENV MALLOC_ARENA_MAX=2

# 8080 앱, 8081 관리 포트(Actuator, 외부 노출 금지. 호스트 127.0.0.1에만 publish)
EXPOSE 8080 8081

# exec 형식: java가 PID 1이 되어 docker stop의 SIGTERM을 직접 받는다(Boot graceful shutdown)
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
