FROM gradle:8.9-jdk17 AS build
WORKDIR /app
COPY server/ .
RUN gradle installDist --no-daemon

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/build/install/relay-server/ .
EXPOSE 8080
CMD ["./bin/relay-server"]
