FROM eclipse-temurin:21-jre-alpine
ARG MODULE=order-service
WORKDIR /app
RUN addgroup -g 1001 -S appgroup && adduser -u 1001 -S appuser -G appgroup
COPY ${MODULE}/target/*.jar app.jar
# Hộp đen chuyến bay (F1-G29): thư mục có sẵn trong image, đúng chủ — volume mới gắn vào đây nhận quyền này.
RUN mkdir -p /data/drone-flight-logs && chown -R appuser:appgroup /app /data/drone-flight-logs
USER appuser
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
