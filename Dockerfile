FROM eclipse-temurin:25-jdk

RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
ENV EAGLER_IN_CONTAINER=1
ENTRYPOINT ["python3", "/app/startup.py"]
