# Builds the assistant module and serves it over HTTP (command: serve). Used by render.yaml.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew :assistant:installDist --no-daemon --console=plain -x test

FROM eclipse-temurin:17-jre
RUN useradd --system --create-home app && mkdir /data && chown app /data
WORKDIR /app
COPY --from=build /src/modules/assistant/build/install/assistant /app
USER app
ENV PORT=10000 BANKING_DATA_DIR=/data BANKING_TRACE_STDOUT=1
EXPOSE 10000
CMD ["/app/bin/assistant", "serve"]
