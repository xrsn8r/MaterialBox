# Builds the server, then runs it on a small Java runtime as an unprivileged user.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx512m installDist

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 materialbox && mkdir /data && chown materialbox /data
COPY --from=build /src/build/install/materialbox-server /opt/materialbox
USER materialbox
ENV MB_DATA=/data \
    JAVA_OPTS="-Xmx192m -XX:+UseSerialGC"
EXPOSE 8080
CMD ["/opt/materialbox/bin/materialbox-server"]
