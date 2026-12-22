# Builds the server, then runs it on a small Java runtime as an unprivileged user.
# Build from the repository root: docker build -f server/Dockerfile .
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew -p server --no-daemon -Dorg.gradle.jvmargs=-Xmx512m installDist

FROM eclipse-temurin:21-jre
LABEL org.opencontainers.image.source=https://github.com/xrsn8r/MaterialBox \
      org.opencontainers.image.description="MaterialBox sync server"
RUN useradd --system --uid 10001 materialbox && mkdir /data && chown materialbox /data
COPY --from=build /src/server/build/install/materialbox-server /opt/materialbox
USER materialbox
# Out of memory ends the server, so Docker starts it afresh instead of leaving it half working.
ENV MB_DATA=/data \
    JAVA_OPTS="-Xmx192m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --start-interval=1s \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /api/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"ok\":true' <&3"]
CMD ["/opt/materialbox/bin/materialbox-server"]
